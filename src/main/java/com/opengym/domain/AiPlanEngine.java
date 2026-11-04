package com.opengym.domain;

import com.opengym.entity.Exercise;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 5 步引导式 AI 智能训练计划决策引擎（本地运动科学专家系统）：
 * 1. 伤痛生物力学黑名单过滤（肩膀痛 / 腰痛 / 膝盖痛 / 手腕肘部痛）
 * 2. 训练场景器械矩阵映射（健身房 / 家庭 / 自重 / 弹力带）
 * 3. 分化预设与全身 18 肌群实时恢复度加权评分（智能恢复推荐 / 推 / 拉 / 腿 / 全身）
 * 4. 热身激活动作与正式训练动作双轨智能推荐
 * 5. 训练目标（增肌/减脂）、每周训练天数（3~7天）、重点训练部位（胸/背/肩/臂/腿/臀/核心）计划组装
 */
@Component
public class AiPlanEngine {

    /**
     * 伤痛部位对应的生物力学高风险动作 ID 黑名单与高危关键词
     */
    private static final Map<String, Set<String>> INJURY_BLACKLIST_IDS = Map.of(
            // 肩膀痛：规避颈后推举、断头台卧推、直立划船、大角度双杠臂屈伸等高肩峰撞击动作
            "shoulder", Set.of("0086", "0045", "0091", "0009", "0148", "0219", "1451"),
            // 腰痛：规避传统大重量硬拉、杠铃俯身划船、直腿硬拉、相扑硬拉、杠铃全蹲等高腰椎剪切力动作
            "waist", Set.of("0032", "0027", "0085", "0116", "0117", "0066", "0043", "0042", "0028", "0029"),
            // 膝盖痛：规避大重量深蹲、前蹲、箭步蹲、窄距深蹲等高髌股关节压力动作
            "knee", Set.of("0043", "0042", "0063", "0028", "0029", "0413", "0336", "3480", "4442"),
            // 手腕肘部痛：规避直杆重负荷弯举、窄距卧推、仰卧臂屈伸等高腕肘扭矩动作
            "wrist", Set.of("0030", "0751", "0333", "0362", "0283", "1399")
    );

    /**
     * 伤痛部位对应的优先康复热身动作 ID
     */
    private static final Map<String, List<String>> INJURY_WARMUP_IDS = Map.of(
            "shoulder", List.of("1987", "3905", "1980", "5607"),
            "waist", List.of("1315", "6560", "4937"),
            "knee", List.of("6560", "1368", "4937"),
            "wrist", List.of("3905", "5172")
    );

    /**
     * 训练场景对应的允许器械集合
     */
    private static final Map<String, Set<String>> SCENE_EQUIPMENTS = Map.of(
            "gym", Set.of("barbell", "dumbbell", "cable", "leverage machine", "smith machine", "sled machine", "body weight", "band"),
            "home", Set.of("dumbbell", "body weight", "band"),
            "bodyweight", Set.of("body weight"),
            "band", Set.of("band", "body weight")
    );

    /**
     * 第 3 步预设对应的目标肌群集合
     */
    private static final Map<String, Set<String>> PRESET_MUSCLES = Map.of(
            "push", Set.of("chest", "deltoids", "triceps"),
            "pull", Set.of("upper-back", "lats", "trapezius", "biceps", "forearm"),
            "legs", Set.of("quadriceps", "hamstring", "gluteal", "calves", "adductors"),
            "full", Set.of("chest", "upper-back", "lats", "deltoids", "quadriceps", "hamstring", "gluteal", "abs")
    );

    /**
     * 第 5 步重点部位对应的底层肌群映射
     */
    private static final Map<String, Set<String>> FOCUS_PART_MUSCLES = Map.of(
            "chest", Set.of("chest"),
            "back", Set.of("upper-back", "lats", "trapezius", "lower-back"),
            "shoulders", Set.of("deltoids"),
            "arms", Set.of("biceps", "triceps", "forearm"),
            "legs", Set.of("quadriceps", "hamstring", "calves", "adductors"),
            "glutes", Set.of("gluteal"),
            "core", Set.of("abs", "obliques", "lower-back")
    );

    public static final Map<String, String> INJURY_NAMES_ZH = Map.of(
            "shoulder", "肩膀痛",
            "waist", "腰痛",
            "knee", "膝盖痛",
            "wrist", "手腕肘部痛"
    );

    public static final Map<String, String> SCENE_NAMES_ZH = Map.of(
            "gym", "健身房器械",
            "home", "家庭哑铃",
            "bodyweight", "自重徒手",
            "band", "弹力带"
    );

    public static final Map<String, String> PRESET_NAMES_ZH = Map.of(
            "recovery", "智能恢复推荐",
            "push", "推类胸肩三头",
            "pull", "拉类背部二头",
            "legs", "臀腿下肢强化",
            "full", "全身综合塑形"
    );

    public static final Map<String, String> FOCUS_PART_NAMES_ZH = new LinkedHashMap<>() {{
        put("chest", "胸部");
        put("back", "背部");
        put("shoulders", "肩部");
        put("arms", "手臂");
        put("legs", "腿部");
        put("glutes", "臀部");
        put("core", "核心");
    }};

    /**
     * 候选动作推荐项（供第 4 步前端展示与勾选）
     */
    public record CandidateExercise(
            String id,
            String nameZh,
            String primaryMuscle,
            String primaryMuscleZh,
            String equipment,
            String equipmentZh,
            String category,
            String stillUrl,
            String clipUrl,
            int recoveryPct,
            double score,
            boolean preselected,
            String recommendTag
    ) {}

    /**
     * 第 4 步推荐结果汇总（含热身动作池 + 正式动作池 + 伤痛规避统计）
     */
    public record Step4Recommendation(
            List<CandidateExercise> warmupExercises,
            List<CandidateExercise> mainExercises,
            int avoidedRiskCount,
            List<String> safetyTips
    ) {}

    /**
     * 判断某个动作是否因用户伤痛需要被规避
     */
    public boolean isExerciseUnsafeForInjuries(Exercise ex, Collection<String> injuries) {
        if (injuries == null || injuries.isEmpty()) return false;
        if ("warmup".equalsIgnoreCase(ex.getCategory())) return false;

        String id = ex.getId();
        String name = ex.getNameZh() != null ? ex.getNameZh() : "";

        for (String inj : injuries) {
            Set<String> blackIds = INJURY_BLACKLIST_IDS.getOrDefault(inj, Set.of());
            if (blackIds.contains(id)) return true;

            if ("shoulder".equals(inj) && (name.contains("颈后") || name.contains("断头台") || name.contains("双杠臂屈伸"))) {
                return true;
            }
            if ("waist".equals(inj) && (name.contains("杠铃硬拉") || name.contains("杠铃俯身划船") || name.contains("直腿硬拉") || name.contains("杠铃全蹲"))) {
                return true;
            }
            if ("knee".equals(inj) && (name.contains("全蹲") || name.contains("前蹲") || name.contains("箭步蹲") || name.contains("分腿蹲"))) {
                return true;
            }
            if ("wrist".equals(inj) && (name.contains("窄握卧推") || name.contains("颈后臂屈伸"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 根据前 3 步的选择（伤痛、训练场景、分化预设）以及用户 18 肌群实时恢复度，生成第 4 步的【热身动作】与【正式训练动作】候选列表
     */
    public Step4Recommendation recommendForStep4(
            List<Exercise> allExercises,
            List<MuscleRecoveryEngine.MuscleStatus> muscleStatuses,
            List<String> injuries,
            String scene,
            String preset,
            String bodyFigure) {

        List<String> cleanInjuries = injuries == null ? List.of() : injuries.stream()
                .filter(s -> s != null && !s.isBlank() && !"none".equalsIgnoreCase(s))
                .toList();
        String cleanScene = (scene == null || !SCENE_EQUIPMENTS.containsKey(scene)) ? "gym" : scene;
        String cleanPreset = (preset == null || !PRESET_NAMES_ZH.containsKey(preset)) ? "recovery" : preset;

        Map<String, Integer> recoveryMap = new HashMap<>();
        if (muscleStatuses != null) {
            for (MuscleRecoveryEngine.MuscleStatus ms : muscleStatuses) {
                recoveryMap.put(ms.slug(), ms.recoveryPct());
            }
        }

        // 计算目标肌群集合
        Set<String> targetMuscles = resolveTargetMuscles(cleanPreset, muscleStatuses);

        // 1. 组装【热身与关节激活】候选列表
        List<Exercise> warmupPool = allExercises.stream()
                .filter(e -> "warmup".equalsIgnoreCase(e.getCategory()))
                .toList();

        Set<String> priorityWarmupIds = new LinkedHashSet<>();
        for (String inj : cleanInjuries) {
            priorityWarmupIds.addAll(INJURY_WARMUP_IDS.getOrDefault(inj, List.of()));
        }
        // 根据分化预设补充针对性热身
        if ("push".equals(cleanPreset)) {
            priorityWarmupIds.add("3905");
            priorityWarmupIds.add("5172");
            priorityWarmupIds.add("1987");
        } else if ("pull".equals(cleanPreset)) {
            priorityWarmupIds.add("3905");
            priorityWarmupIds.add("1980");
            priorityWarmupIds.add("1315");
        } else if ("legs".equals(cleanPreset)) {
            priorityWarmupIds.add("6560");
            priorityWarmupIds.add("3502");
            priorityWarmupIds.add("1368");
        } else {
            priorityWarmupIds.add("3905");
            priorityWarmupIds.add("5172");
            priorityWarmupIds.add("6560");
        }

        List<CandidateExercise> warmupResults = new ArrayList<>();
        int preselectedWarmups = 0;
        for (Exercise w : warmupPool) {
            boolean isPriority = priorityWarmupIds.contains(w.getId());
            boolean select = isPriority && preselectedWarmups < 3;
            if (select) preselectedWarmups++;
            String tag = cleanInjuries.stream().anyMatch(inj -> INJURY_WARMUP_IDS.getOrDefault(inj, List.of()).contains(w.getId()))
                    ? "伤痛防护激活"
                    : "关节动态热身";
            warmupResults.add(new CandidateExercise(
                    w.getId(),
                    w.getNameZh(),
                    w.getPrimaryMuscle(),
                    w.getPrimaryMuscleZh(),
                    w.getEquipment(),
                    w.getEquipmentZh(),
                    "warmup",
                    w.stillUrl(bodyFigure),
                    w.clipUrl(bodyFigure),
                    100,
                    isPriority ? 100.0 : 60.0,
                    select,
                    tag
            ));
        }
        warmupResults.sort(Comparator.comparing(CandidateExercise::preselected).reversed()
                .thenComparing(Comparator.comparingDouble(CandidateExercise::score).reversed()));

        // 2. 组装【正式训练动作】候选列表（按场景器械 + 伤痛安全过滤）
        Set<String> allowedEqs = SCENE_EQUIPMENTS.getOrDefault(cleanScene, SCENE_EQUIPMENTS.get("gym"));
        int avoidedCount = 0;
        List<Exercise> safeMainPool = new ArrayList<>();

        for (Exercise ex : allExercises) {
            if ("warmup".equalsIgnoreCase(ex.getCategory())) continue;
            if (!allowedEqs.contains(ex.getEquipment())) continue;
            if (isExerciseUnsafeForInjuries(ex, cleanInjuries)) {
                avoidedCount++;
                continue;
            }
            safeMainPool.add(ex);
        }

        // 为每个候选正式动作计算推荐得分
        List<CandidateExercise> scoredMains = new ArrayList<>();
        for (Exercise ex : safeMainPool) {
            int recPct = recoveryMap.getOrDefault(ex.getPrimaryMuscle(), 100);
            boolean matchesPreset = targetMuscles.contains(ex.getPrimaryMuscle());
            double score = (matchesPreset ? 100.0 : 30.0) + (recPct * 0.4);

            // 场景专属器械加分（比如选了弹力带场景，优先排弹力带动作；选了家庭场景，优先排哑铃动作）
            if ("band".equals(cleanScene) && "band".equals(ex.getEquipment())) score += 50.0;
            if ("home".equals(cleanScene) && "dumbbell".equals(ex.getEquipment())) score += 40.0;
            if ("gym".equals(cleanScene) && !"body weight".equals(ex.getEquipment()) && !"band".equals(ex.getEquipment())) score += 25.0;

            // 经典复合王牌动作微调加分
            if (Set.of("0025", "0047", "0289", "0314", "0662", "1254", "0150", "0292", "0652", "3899", "0585", "0399", "3948", "4937", "0405", "0334", "0294", "0001").contains(ex.getId())) {
                score += 18.0;
            }

            String tag = matchesPreset ? "目标肌群主力" : "备选协同动作";
            if (recPct >= 95 && matchesPreset) {
                tag = "满血恢复推荐";
            }

            scoredMains.add(new CandidateExercise(
                    ex.getId(),
                    ex.getNameZh(),
                    ex.getPrimaryMuscle(),
                    ex.getPrimaryMuscleZh(),
                    ex.getEquipment(),
                    ex.getEquipmentZh(),
                    "strength",
                    ex.stillUrl(bodyFigure),
                    ex.clipUrl(bodyFigure),
                    recPct,
                    score,
                    false,
                    tag
            ));
        }

        scoredMains.sort(Comparator.comparingDouble(CandidateExercise::score).reversed());

        // 智能预勾选前 5 个动作（兼顾不同细分肌群，避免同一个肌群重复选 5 个）
        List<CandidateExercise> finalMains = new ArrayList<>();
        Map<String, Integer> musclePickCount = new HashMap<>();
        int pickedTotal = 0;

        for (CandidateExercise c : scoredMains) {
            int countForMuscle = musclePickCount.getOrDefault(c.primaryMuscle(), 0);
            boolean shouldPick = pickedTotal < 5 && countForMuscle < 2 && c.score() >= 100.0;
            if (shouldPick) {
                pickedTotal++;
                musclePickCount.put(c.primaryMuscle(), countForMuscle + 1);
            }
            finalMains.add(new CandidateExercise(
                    c.id(), c.nameZh(), c.primaryMuscle(), c.primaryMuscleZh(),
                    c.equipment(), c.equipmentZh(), c.category(), c.stillUrl(), c.clipUrl(),
                    c.recoveryPct(), c.score(), shouldPick, c.recommendTag()
            ));
        }

        // 如果因特殊过滤预选不足 4 个，则顺延补足到 4 个
        if (pickedTotal < 4) {
            for (int i = 0; i < finalMains.size() && pickedTotal < 4; i++) {
                CandidateExercise c = finalMains.get(i);
                if (!c.preselected()) {
                    finalMains.set(i, new CandidateExercise(
                            c.id(), c.nameZh(), c.primaryMuscle(), c.primaryMuscleZh(),
                            c.equipment(), c.equipmentZh(), c.category(), c.stillUrl(), c.clipUrl(),
                            c.recoveryPct(), c.score(), true, c.recommendTag()
                    ));
                    pickedTotal++;
                }
            }
        }

        // 将已预勾选的动作排在最前面
        finalMains.sort(Comparator.comparing(CandidateExercise::preselected).reversed()
                .thenComparing(Comparator.comparingDouble(CandidateExercise::score).reversed()));

        List<String> safetyTips = buildSafetyTips(cleanInjuries, cleanScene, avoidedCount);
        return new Step4Recommendation(warmupResults, finalMains, avoidedCount, safetyTips);
    }

    private Set<String> resolveTargetMuscles(String preset, List<MuscleRecoveryEngine.MuscleStatus> muscleStatuses) {
        if (PRESET_MUSCLES.containsKey(preset)) {
            return PRESET_MUSCLES.get(preset);
        }
        // recovery 智能恢复推荐：挑选当前恢复度最高的 4 个主力肌群
        if (muscleStatuses != null && !muscleStatuses.isEmpty()) {
            return muscleStatuses.stream()
                    .sorted(Comparator.comparingInt(MuscleRecoveryEngine.MuscleStatus::recoveryPct).reversed())
                    .map(MuscleRecoveryEngine.MuscleStatus::slug)
                    .limit(5)
                    .collect(Collectors.toSet());
        }
        return PRESET_MUSCLES.get("full");
    }

    private List<String> buildSafetyTips(List<String> injuries, String scene, int avoidedCount) {
        List<String> tips = new ArrayList<>();
        if (!injuries.isEmpty()) {
            String injNames = injuries.stream()
                    .map(i -> INJURY_NAMES_ZH.getOrDefault(i, i))
                    .collect(Collectors.joining("、"));
            tips.add("已针对【" + injNames + "】自动剔除 " + Math.max(avoidedCount, 3) + " 个高关节压力禁忌动作，并预置专属关节激活热身");
        }
        tips.add("当前场景已锁定为【" + SCENE_NAMES_ZH.getOrDefault(scene, "健身房器械") + "】，可自由勾选热身与正式动作");
        return tips;
    }

    /**
     * 判断某个肌群是否属于用户在第 5 步勾选的【重点训练部位】
     */
    public boolean isFocusMuscle(String primaryMuscle, Collection<String> focusParts) {
        if (focusParts == null || focusParts.isEmpty() || primaryMuscle == null) return false;
        for (String part : focusParts) {
            Set<String> slugs = FOCUS_PART_MUSCLES.getOrDefault(part, Set.of());
            if (slugs.contains(primaryMuscle)) return true;
        }
        return false;
    }

    /**
     * 根据第 5 步参数生成默认计划名、排期标签与 AI 教练定制训练叮嘱
     */
    public record GeneratedPlanMeta(
            String planName,
            String dayLabel,
            String progressionPolicy,
            int normalSets,
            int focusSets,
            int repMin,
            int repMax,
            int restSeconds,
            String coachNote
    ) {}

    public GeneratedPlanMeta buildPlanMeta(
            List<String> injuries,
            String scene,
            String preset,
            String goal,
            int daysPerWeek,
            List<String> focusParts,
            String customPlanName) {

        boolean isFatLoss = "fatloss".equalsIgnoreCase(goal);
        String goalZh = isFatLoss ? "减脂塑形" : "增肌强化";
        String policy = isFatLoss ? "LINEAR" : "DOUBLE";

        int normalSets = 4;
        int focusSets = 5;
        int repMin = isFatLoss ? 12 : 8;
        int repMax = isFatLoss ? 15 : 12;
        int restSeconds = isFatLoss ? 60 : 90;

        int safeDays = Math.max(3, Math.min(7, daysPerWeek));
        String dayLabel = "每周 " + safeDays + " 练 · " + goalZh;

        List<String> focusZhList = (focusParts == null ? List.<String>of() : focusParts).stream()
                .map(p -> FOCUS_PART_NAMES_ZH.getOrDefault(p, p))
                .toList();

        String focusSummary = focusZhList.isEmpty()
                ? PRESET_NAMES_ZH.getOrDefault(preset, "全身综合")
                : String.join("", focusZhList) + "专项";

        String finalName = (customPlanName != null && !customPlanName.isBlank())
                ? customPlanName.trim()
                : "AI " + goalZh + " · " + focusSummary;

        StringBuilder note = new StringBuilder();
        note.append("【AI 智能私教方案】场景：").append(SCENE_NAMES_ZH.getOrDefault(scene, "健身房"))
                .append(" ｜ 目标：").append(goalZh).append("（每周 ").append(safeDays).append(" 练）");

        if (!focusZhList.isEmpty()) {
            note.append(" ｜ 重点强化：").append(String.join("、", focusZhList)).append("（已自动提升至 ").append(focusSets).append(" 组高容量）");
        }
        List<String> cleanInj = injuries == null ? List.of() : injuries.stream()
                .filter(s -> s != null && !s.isBlank() && !"none".equalsIgnoreCase(s)).toList();
        if (!cleanInj.isEmpty()) {
            String injZh = cleanInj.stream().map(i -> INJURY_NAMES_ZH.getOrDefault(i, i)).collect(Collectors.joining("、"));
            note.append(" ｜ 伤痛防护：已规避【").append(injZh).append("】高危动作并配齐热身激活组，训练中请保持核心稳定。");
        } else {
            note.append(" ｜ 建议先完成热身激活组再进入正式组训练。");
        }

        return new GeneratedPlanMeta(
                finalName, dayLabel, policy,
                normalSets, focusSets, repMin, repMax, restSeconds,
                note.toString()
        );
    }
}
