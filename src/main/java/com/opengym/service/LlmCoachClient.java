package com.opengym.service;

import com.opengym.domain.AiPlanEngine;
import com.opengym.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 云端大语言模型客户端（基于 Java 21 原生 HttpClient）：
 * 支持对接 Google Gemini（含 AIza 与 AQ. 密钥）、DeepSeek、通义千问等一切兼容 /v1/chat/completions 的大模型接口。
 * 自动读取系统网络代理配置以确保 Google Gemini 等海外接口在国内网络环境下秒级连通。
 */
@Service
public class LlmCoachClient {

    private static final Logger log = LoggerFactory.getLogger(LlmCoachClient.class);

    private final JsonMapper jsonMapper;
    private final HttpClient directClient;
    private volatile HttpClient proxiedClient;

    public LlmCoachClient(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
        System.setProperty("java.net.useSystemProxies", "true");
        this.directClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        this.proxiedClient = buildWindowsSystemProxyClient();
    }

    /**
     * 自动探测 Windows 系统代理或环境变量代理（用于访问 Google Gemini / OpenAI 接口）
     */
    private HttpClient buildWindowsSystemProxyClient() {
        try {
            // 1. 先检查环境变量 HTTPS_PROXY / HTTP_PROXY
            for (String envKey : List.of("HTTPS_PROXY", "https_proxy", "HTTP_PROXY", "http_proxy")) {
                String val = System.getenv(envKey);
                if (val != null && !val.isBlank()) {
                    InetSocketAddress addr = parseProxyAddress(val);
                    if (addr != null) {
                        log.info("已启用环境变量代理连接云端大模型: {}:{}", addr.getHostString(), addr.getPort());
                        return HttpClient.newBuilder()
                                .proxy(ProxySelector.of(addr))
                                .connectTimeout(Duration.ofSeconds(6))
                                .build();
                    }
                }
            }
            // 2. 读取 Windows 注册表 Internet Settings 代理
            Process p = new ProcessBuilder(
                    "reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings",
                    "/v", "ProxyServer"
            ).redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.contains("ProxyServer") && line.contains("REG_SZ")) {
                        String[] parts = line.trim().split("\\s+");
                        String proxyVal = parts[parts.length - 1];
                        InetSocketAddress addr = parseProxyAddress(proxyVal);
                        if (addr != null) {
                            log.info("已自动挂载 Windows 系统代理连接 Gemini 大模型: {}:{}", addr.getHostString(), addr.getPort());
                            return HttpClient.newBuilder()
                                    .proxy(ProxySelector.of(addr))
                                    .connectTimeout(Duration.ofSeconds(6))
                                    .build();
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return HttpClient.newBuilder()
                .proxy(ProxySelector.getDefault())
                .connectTimeout(Duration.ofSeconds(6))
                .build();
    }

    private InetSocketAddress parseProxyAddress(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim()
                .replace("http://", "")
                .replace("https://", "")
                .replace("/", "");
        if (clean.contains(";")) {
            clean = clean.split(";")[0];
        }
        if (clean.contains("=")) {
            clean = clean.substring(clean.indexOf('=') + 1);
        }
        int colon = clean.lastIndexOf(':');
        if (colon > 0 && colon < clean.length() - 1) {
            String host = clean.substring(0, colon);
            int port = Integer.parseInt(clean.substring(colon + 1));
            return new InetSocketAddress(host, port);
        }
        return null;
    }

    private HttpClient selectClientForUrl(String url) {
        if (url != null && (url.contains("googleapis.com") || url.contains("openai.com"))) {
            return proxiedClient != null ? proxiedClient : directClient;
        }
        return directClient;
    }

    /**
     * 判断当前用户是否启用了云端大模型且配置了有效 API Key
     */
    public boolean isCloudLlmEnabled(User user) {
        if (user == null) return false;
        String provider = user.getAiProvider();
        String key = user.getAiApiKey();
        return provider != null && !"local".equalsIgnoreCase(provider)
                && key != null && !key.isBlank();
    }

    public boolean isGeminiKey(String key) {
        if (key == null) return false;
        String k = key.trim();
        return k.startsWith("AIza") || k.startsWith("AQ.");
    }

    public record ProviderCandidate(String name, String baseUrl, String defaultModel) {}

    private static final List<ProviderCandidate> KNOWN_PROVIDERS = List.of(
            new ProviderCandidate("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-flash-lite-latest"),
            new ProviderCandidate("DeepSeek", "https://api.deepseek.com/v1/chat/completions", "deepseek-chat"),
            new ProviderCandidate("阿里云百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen-plus"),
            new ProviderCandidate("月之暗面 Kimi", "https://api.moonshot.cn/v1/chat/completions", "moonshot-v1-8k"),
            new ProviderCandidate("硅基流动", "https://api.siliconflow.cn/v1/chat/completions", "Qwen/Qwen2.5-7B-Instruct"),
            new ProviderCandidate("智谱清言 GLM", "https://open.bigmodel.cn/api/paas/v4/chat/completions", "glm-4-flash"),
            new ProviderCandidate("OpenAI", "https://api.openai.com/v1/chat/completions", "gpt-4o-mini"),
            new ProviderCandidate("Groq", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
            new ProviderCandidate("xAI Grok", "https://api.x.ai/v1/chat/completions", "grok-2-latest")
    );

    /**
     * 通过标准 GET /models 接口自动查询某把密钥在该厂商旗下有权限调用的模型名称
     */
    private String fetchBestModelFromModelsEndpoint(String chatEndpoint, String key, String fallbackModel) {
        try {
            String modelsUrl = chatEndpoint.replace("/chat/completions", "/models");
            HttpClient client = selectClientForUrl(modelsUrl);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(modelsUrl))
                    .header("Authorization", "Bearer " + key)
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                JsonNode data = jsonMapper.readTree(resp.body()).path("data");
                if (data.isArray() && !data.isEmpty()) {
                    List<String> ids = new java.util.ArrayList<>();
                    for (JsonNode item : data) {
                        String id = item.path("id").asString("");
                        if (id.startsWith("models/")) {
                            id = id.substring("models/".length());
                        }
                        if (!id.isBlank()) {
                            ids.add(id);
                        }
                    }
                    // 优先选择常用高速对话模型
                    for (String preferred : List.of(
                            "gemini-flash-lite-latest", "gemini-3.5-flash", "deepseek-chat",
                            "qwen-plus", "qwen-turbo", "moonshot-v1-8k", "glm-4-flash", "gpt-4o-mini")) {
                        if (ids.contains(preferred)) {
                            return preferred;
                        }
                    }
                    return ids.get(0);
                }
            }
        } catch (Exception ignored) {
        }
        return fallbackModel;
    }

    /**
     * 实时验证用户的 API Key 连通性：
     * 支持“只填密钥、不填模型和地址”，自动通过【密钥前缀指纹 + /models 接口探测 + 实测握手】识别出厂商与模型！
     */
    public Map<String, Object> verifyKeyConnectivity(String rawKey, String rawModel, String rawBaseUrl) {
        Map<String, Object> result = new LinkedHashMap<>();
        String key = rawKey == null ? "" : rawKey.trim();
        if (key.isEmpty()) {
            result.put("ok", false);
            result.put("message", "请先粘贴接口密钥");
            return result;
        }

        // 构建候选厂商队列：如果用户明确填了地址或特征明显，优先探测对应厂商；如果是通用 sk- 密钥且未填地址，则自动轮询主流厂商
        List<ProviderCandidate> candidates = new java.util.ArrayList<>();
        if (rawBaseUrl != null && !rawBaseUrl.isBlank()) {
            String customUrl = resolveEndpointFromKeyAndModel(key, rawModel, rawBaseUrl);
            String initModel = (rawModel != null && !rawModel.isBlank()) ? rawModel.trim() : "deepseek-chat";
            candidates.add(new ProviderCandidate("自定义接口", customUrl, initModel));
        } else if (isGeminiKey(key)) {
            candidates.add(KNOWN_PROVIDERS.get(0));
        } else if (key.startsWith("sk-proj-") || key.startsWith("sk-svcacct-")) {
            candidates.add(KNOWN_PROVIDERS.get(6)); // OpenAI
        } else if (key.startsWith("gsk_")) {
            candidates.add(KNOWN_PROVIDERS.get(7)); // Groq
        } else if (key.startsWith("xai-")) {
            candidates.add(KNOWN_PROVIDERS.get(8)); // xAI
        } else {
            // 通用 sk- 开头密钥：自动按国内高频厂商顺序探测（DeepSeek -> 阿里云 -> Kimi -> 硅基流动 -> 智谱 -> OpenAI）
            candidates.addAll(KNOWN_PROVIDERS.subList(1, 7));
        }

        String lastErr = "";
        for (ProviderCandidate cand : candidates) {
            String baseUrl = cand.baseUrl();
            HttpClient client = selectClientForUrl(baseUrl);

            // 先尝试通过 GET /models 动态拉取该密钥旗下真实可用的模型名
            String discoveredModel = (rawModel != null && !rawModel.isBlank())
                    ? rawModel.trim()
                    : fetchBestModelFromModelsEndpoint(baseUrl, key, cand.defaultModel());
            if (isGeminiKey(key) && "gemini-2.5-flash".equalsIgnoreCase(discoveredModel)) {
                discoveredModel = "gemini-flash-lite-latest";
            }

            List<String> modelsToTry = isGeminiKey(key)
                    ? List.of(discoveredModel, "gemini-flash-lite-latest", "gemini-3.5-flash")
                    : List.of(discoveredModel, cand.defaultModel());

            for (String tryModel : modelsToTry.stream().distinct().toList()) {
                try {
                    Map<String, Object> payload = Map.of(
                            "model", tryModel,
                            "max_tokens", 60,
                            "messages", List.of(
                                    Map.of("role", "user", "content", "请用一句话（25字以内）向正在使用《子瑞GYM》的健身者打个招呼。")
                            )
                    );
                    String body = jsonMapper.writeValueAsString(payload);
                    HttpRequest req = HttpRequest.newBuilder()
                            .uri(URI.create(baseUrl))
                            .header("Content-Type", "application/json")
                            .header("Authorization", "Bearer " + key)
                            .timeout(Duration.ofSeconds(6))
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build();

                    HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                    if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                        JsonNode root = jsonMapper.readTree(resp.body());
                        String reply = root.path("choices").path(0).path("message").path("content").asString("").trim();
                        String actualModel = root.path("model").asString(tryModel);
                        if (actualModel.startsWith("models/")) {
                            actualModel = actualModel.substring("models/".length());
                        }
                        result.put("ok", true);
                        result.put("providerName", cand.name());
                        result.put("model", tryModel);
                        result.put("baseUrl", baseUrl);
                        result.put("reply", reply);
                        result.put("message", "✅ 已自动识别【" + cand.name() + "】并连通模型：" + tryModel);
                        return result;
                    } else {
                        lastErr = "HTTP " + resp.statusCode();
                    }
                } catch (Exception e) {
                    lastErr = e.getMessage();
                }
            }
        }

        result.put("ok", false);
        result.put("message", "未能自动匹配该密钥所属厂商或模型（" + lastErr + "），请检查密钥是否有效或手动填写接口地址");
        return result;
    }

    /**
     * 调用云端大模型生成专属训练计划诊断与教练叮嘱；若未配置或超时则立即返回本地专家引擎结果
     */
    public String generateCoachNoteWithFallback(
            User user,
            List<String> injuries,
            String scene,
            String preset,
            String goal,
            int daysPerWeek,
            List<String> focusParts,
            List<String> warmupNames,
            List<String> mainNames,
            String fallbackNote) {

        if (!isCloudLlmEnabled(user)) {
            return fallbackNote;
        }

        String key = user.getAiApiKey().trim();
        String primaryModel = resolveModelName(user);
        String baseUrl = resolveEndpointFromKeyAndModel(key, primaryModel, user.getAiBaseUrl());
        HttpClient client = selectClientForUrl(baseUrl);

        String injZh = (injuries == null || injuries.isEmpty())
                ? "无伤痛"
                : injuries.stream().map(i -> AiPlanEngine.INJURY_NAMES_ZH.getOrDefault(i, i)).collect(Collectors.joining("、"));
        String sceneZh = AiPlanEngine.SCENE_NAMES_ZH.getOrDefault(scene, "健身房");
        String presetZh = AiPlanEngine.PRESET_NAMES_ZH.getOrDefault(preset, "智能恢复推荐");
        String goalZh = "fatloss".equalsIgnoreCase(goal) ? "减脂塑形" : "增肌强化";
        String focusZh = (focusParts == null || focusParts.isEmpty())
                ? "全身均衡"
                : focusParts.stream().map(p -> AiPlanEngine.FOCUS_PART_NAMES_ZH.getOrDefault(p, p)).collect(Collectors.joining("、"));

        String userPrompt = String.format(
                "请为以下学员生成一段简明专业（80~120字以内，纯中文无英文括号）的《AI私教训练计划指导建议》：\n" +
                "- 伤痛情况：%s\n" +
                "- 训练场景：%s\n" +
                "- 分化预设：%s\n" +
                "- 核心目标：%s（每周 %d 练，重点强化：%s）\n" +
                "- 已选热身动作：%s\n" +
                "- 已选正式动作：%s\n" +
                "请直接输出指导正文，包含伤痛保护提醒、热身与正式组发力节奏建议。",
                injZh, sceneZh, presetZh, goalZh, daysPerWeek, focusZh,
                warmupNames.isEmpty() ? "常规关节热身" : String.join("、", warmupNames),
                mainNames.isEmpty() ? "复合主力动作" : String.join("、", mainNames)
        );

        List<String> modelsToTry = isGeminiKey(key)
                ? List.of(primaryModel, "gemini-flash-lite-latest", "gemini-3.5-flash")
                : List.of(primaryModel);

        for (String model : modelsToTry.stream().distinct().toList()) {
            try {
                Map<String, Object> payload = Map.of(
                        "model", model,
                        "temperature", 0.6,
                        "max_tokens", 240,
                        "messages", List.of(
                                Map.of("role", "system", "content", "你是一位资深运动康复师与国家队体能私教，语言简练专业、纯中文表达。"),
                                Map.of("role", "user", "content", userPrompt)
                        )
                );

                String requestBody = jsonMapper.writeValueAsString(payload);
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + key)
                        .timeout(Duration.ofSeconds(8))
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                        .build();

                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    JsonNode root = jsonMapper.readTree(response.body());
                    String content = root.path("choices").path(0).path("message").path("content").asString("");
                    if (content != null && !content.isBlank()) {
                        return "🤖 【AI 私教诊断】" + content.trim().replaceAll("\\s+", " ");
                    }
                } else {
                    log.warn("云端大模型 {} 返回状态码: {}", model, response.statusCode());
                }
            } catch (Exception e) {
                log.warn("调用云端大模型 {} 异常: {}", model, e.getMessage());
            }
        }
        return fallbackNote;
    }

    /**
     * AI 智能计划生成后的多轮互动私教对话：
     * 自动携带当前生成的计划详情（热身动作、正式动作、伤痛与目标），支持用户围绕计划自由追问。
     */
    public Map<String, Object> chatWithCoach(
            User user,
            String planContext,
            List<Map<String, String>> history,
            String userMessage) {

        Map<String, Object> result = new LinkedHashMap<>();
        String cleanMsg = userMessage == null ? "" : userMessage.trim();
        if (cleanMsg.isEmpty()) {
            result.put("ok", false);
            result.put("reply", "请输入您想咨询的问题。");
            return result;
        }

        if (!isCloudLlmEnabled(user)) {
            result.put("ok", true);
            result.put("mode", "local");
            result.put("model", "内置运动科学专家引擎");
            result.put("reply", buildLocalCoachReply(planContext, cleanMsg));
            return result;
        }

        String key = user.getAiApiKey().trim();
        String primaryModel = resolveModelName(user);
        String baseUrl = resolveEndpointFromKeyAndModel(key, primaryModel, user.getAiBaseUrl());
        HttpClient client = selectClientForUrl(baseUrl);

        String systemPrompt = "你是一位资深运动康复师与国家队体能私教，正在《子瑞GYM》软件中为学员提供一对一训练计划答疑。\n"
                + "请用简明、专业、有温度的纯中文回答（每次回复控制在180字以内，分点清晰，不要夹杂英文括号注释）。\n"
                + "学员当前刚生成的训练计划背景如下：\n"
                + (planContext == null || planContext.isBlank() ? "常规增肌塑形计划" : planContext);

        List<Map<String, String>> messages = new java.util.ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        if (history != null) {
            int start = Math.max(0, history.size() - 8);
            for (int i = start; i < history.size(); i++) {
                Map<String, String> turn = history.get(i);
                String r = turn.getOrDefault("role", "user");
                String c = turn.getOrDefault("content", "");
                if (!c.isBlank() && ("user".equals(r) || "assistant".equals(r))) {
                    messages.add(Map.of("role", r, "content", c));
                }
            }
        }
        messages.add(Map.of("role", "user", "content", cleanMsg));

        List<String> modelsToTry = isGeminiKey(key)
                ? List.of(primaryModel, "gemini-flash-lite-latest", "gemini-3.5-flash")
                : List.of(primaryModel);

        String lastErr = "";
        for (String model : modelsToTry.stream().distinct().toList()) {
            try {
                Map<String, Object> payload = Map.of(
                        "model", model,
                        "temperature", 0.65,
                        "max_tokens", 420,
                        "messages", messages
                );
                String requestBody = jsonMapper.writeValueAsString(payload);
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + key)
                        .timeout(Duration.ofSeconds(12))
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                        .build();

                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    JsonNode root = jsonMapper.readTree(response.body());
                    String content = root.path("choices").path(0).path("message").path("content").asString("");
                    if (content != null && !content.isBlank()) {
                        result.put("ok", true);
                        result.put("mode", "cloud");
                        result.put("model", model);
                        result.put("reply", content.trim());
                        return result;
                    }
                } else {
                    lastErr = "HTTP " + response.statusCode();
                }
            } catch (Exception e) {
                lastErr = e.getMessage();
            }
        }

        // 若云端请求偶发异常，平滑回退到本地专家答疑并提示原因
        result.put("ok", true);
        result.put("mode", "fallback");
        result.put("model", "内置运动科学专家引擎");
        result.put("reply", buildLocalCoachReply(planContext, cleanMsg) + "\n\n（注：云端大模型请求超时或异常 [" + lastErr + "]，以上由本地运动科学引擎为您解答）");
        return result;
    }

    private String buildLocalCoachReply(String planContext, String msg) {
        if (msg.contains("热身") || msg.contains("激活")) {
            return "🔥 热身激活组的核心目的是提升关节滑液分泌并唤醒目标肌群神经募集。建议热身动作控制在 12~15 次轻负荷、RPE 不超过 6，切勿在热身组力竭，把体能留给后面的正式复合组。";
        }
        if (msg.contains("伤") || msg.contains("痛") || msg.contains("注意")) {
            return "🛡️ 针对您的伤痛保护原则：所有正式组请严格遵循“无痛行程范围”，离心下放控制在 2~3 秒，切忌在关节底部借力弹震。若某一组出现刺痛感，请立即降低 15% 重量或切换为弹力带/固定器械替代动作。";
        }
        if (msg.contains("吃") || msg.contains("饮食") || msg.contains("蛋白")) {
            return "🍱 训练营养建议：练前 45~60 分钟可补充 30~40g 快碳（如一根香蕉或燕麦）以维持训练泵感；练后 30 分钟内补充 25~35g 优质蛋白质（乳清蛋白、鸡胸肉或鸡蛋），全天蛋白质摄入保持在每公斤体重 1.6~2.0g。";
        }
        if (msg.contains("替") || msg.contains("换") || msg.contains("器械")) {
            return "🔄 动作平替原则：遵循“相同动作模式与主働肌群”替换。例如杠铃推类可平替为哑铃推或固定器械推胸；大重量下肢复合动作若器械排队，可改用保加利亚分腿蹲或高脚杯深蹲维持同等训练容量。";
        }
        return "💡 针对您当前生成的计划（" + (planContext != null && !planContext.isBlank() ? planContext : "智能训练计划") + "）：建议前两周将主项控制在保留 2 次余力（RPE 8），当所有目标组均达到次数上限后，下一次训练系统会自动为您递增 2.5kg。您可以在右上角接入云端大模型 API 获取更深度的定制问答！";
    }

    public String resolveModelName(User user) {
        String customModel = user.getAiModel();
        String key = user.getAiApiKey() != null ? user.getAiApiKey().trim() : "";
        if (customModel != null && !customModel.isBlank()) {
            if (isGeminiKey(key) && "gemini-2.5-flash".equalsIgnoreCase(customModel.trim())) {
                return "gemini-flash-lite-latest";
            }
            return customModel.trim();
        }
        if (isGeminiKey(key)) {
            return "gemini-flash-lite-latest";
        }
        return "deepseek-chat";
    }

    public String resolveEndpointFromKeyAndModel(String key, String model, String customBaseUrl) {
        if (customBaseUrl != null && !customBaseUrl.isBlank()) {
            String trimmed = customBaseUrl.trim();
            if (!trimmed.endsWith("/chat/completions")) {
                if (trimmed.endsWith("/v1") || trimmed.endsWith("/openai")) return trimmed + "/chat/completions";
                if (trimmed.endsWith("/")) return trimmed + "v1/chat/completions";
            }
            return trimmed;
        }
        String mLower = (model == null ? "" : model).toLowerCase();
        if (isGeminiKey(key) || mLower.contains("gemini")) {
            return "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
        }
        if (mLower.contains("qwen")) {
            return "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions";
        }
        if (mLower.contains("glm")) {
            return "https://open.bigmodel.cn/api/paas/v4/chat/completions";
        }
        if (mLower.contains("moonshot") || mLower.contains("kimi")) {
            return "https://api.moonshot.cn/v1/chat/completions";
        }
        if (mLower.contains("gpt") || mLower.startsWith("o1") || mLower.startsWith("o3")) {
            return "https://api.openai.com/v1/chat/completions";
        }
        return "https://api.deepseek.com/v1/chat/completions";
    }
}
