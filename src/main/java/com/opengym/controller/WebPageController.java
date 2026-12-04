package com.opengym.controller;

import com.opengym.domain.AiPlanEngine;
import com.opengym.domain.MuscleRecoveryEngine;
import com.opengym.domain.OneRmEngine;
import com.opengym.domain.PlateCalculator;
import com.opengym.entity.*;
import com.opengym.repository.*;
import com.opengym.service.GymService;
import com.opengym.service.LlmCoachClient;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.*;

/**
 * 纯 Java 全栈服务端渲染主控制器（Spring MVC + Thymeleaf）
 */
@Controller
public class WebPageController {

    private final GymService gymService;
    private final ExerciseRepository exerciseRepo;
    private final RoutineRepository routineRepo;
    private final WorkoutLogRepository workoutRepo;
    private final BodyMetricRepository bodyMetricRepo;
    private final PlateCalculator plateCalculator;
    private final AiPlanEngine aiPlanEngine;
    private final LlmCoachClient llmCoachClient;

    public WebPageController(
            GymService gymService,
            ExerciseRepository exerciseRepo,
            RoutineRepository routineRepo,
            WorkoutLogRepository workoutRepo,
            BodyMetricRepository bodyMetricRepo,
            PlateCalculator plateCalculator,
            AiPlanEngine aiPlanEngine,
            LlmCoachClient llmCoachClient) {
        this.gymService = gymService;
        this.exerciseRepo = exerciseRepo;
        this.routineRepo = routineRepo;
        this.workoutRepo = workoutRepo;
        this.bodyMetricRepo = bodyMetricRepo;
        this.plateCalculator = plateCalculator;
        this.aiPlanEngine = aiPlanEngine;
        this.llmCoachClient = llmCoachClient;
    }

    private User currentUser(HttpSession session) {
        Long uid = (Long) session.getAttribute("OPENGYM_UID");
        User u = gymService.getCurrentOrDefaultUser(uid);
        session.setAttribute("OPENGYM_UID", u.getId());
        return u;
    }

    private void bindCommonLayout(Model model, User user, String activeNav) {
        model.addAttribute("user", user);
        model.addAttribute("activeNav", activeNav);
        // 判断是否为自定义 #rrggbb 颜色
        boolean isCustomHex = user.getAccent() != null && user.getAccent().startsWith("#");
        model.addAttribute("isCustomAccent", isCustomHex);
    }

    @GetMapping("/")
    public String root() {
        return "redirect:/home";
    }

    /**
     * 1. 首页看板 + 全身 18 肌群指数半衰期恢复热力图 (SVG)
     */
    @GetMapping("/home")
    public String home(HttpSession session, Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "home");

        List<MuscleRecoveryEngine.MuscleStatus> muscles = gymService.evaluateUserMuscleRecovery(user);
        Map<String, String> muscleColorMap = new LinkedHashMap<>();
        Map<String, Integer> muscleRecoveryMap = new LinkedHashMap<>();
        long trainedCount = 0;
        for (MuscleRecoveryEngine.MuscleStatus ms : muscles) {
            muscleColorMap.put(ms.slug(), ms.heatColor());
            muscleRecoveryMap.put(ms.slug(), ms.recoveryPct());
            if (!"untrained".equals(ms.state())) trainedCount++;
        }

        List<Routine> routines = routineRepo.findByUserIdOrderBySortOrderAscIdAsc(user.getId());
        List<WorkoutLog> workouts = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        List<BodyMetric> metrics = bodyMetricRepo.findByUserIdOrderByRecordedDateDesc(user.getId());

        double totalVolumeKg = workouts.stream().mapToDouble(WorkoutLog::getTotalVolumeKg).sum();
        int totalSets = workouts.stream().mapToInt(WorkoutLog::getTotalSets).sum();
        Double latestWeight = metrics.isEmpty() ? null : metrics.get(0).getWeightKg();

        // 智能推荐今日训练分化
        Routine recommendedRoutine = routines.isEmpty() ? null : routines.get(0);

        model.addAttribute("muscles", muscles);
        model.addAttribute("muscleColorMap", muscleColorMap);
        model.addAttribute("muscleRecoveryMap", muscleRecoveryMap);
        model.addAttribute("trainedCount", trainedCount);
        model.addAttribute("routines", routines);
        model.addAttribute("recommendedRoutine", recommendedRoutine);
        model.addAttribute("recentWorkouts", workouts.stream().limit(5).toList());
        model.addAttribute("totalWorkouts", workouts.size());
        model.addAttribute("totalVolumeTons", String.format("%.1f", totalVolumeKg / 1000.0));
        model.addAttribute("totalSets", totalSets);
        model.addAttribute("latestWeight", latestWeight);

        return "home";
    }

    @PostMapping("/home/clear-data")
    public String clearHomeData(HttpSession session, RedirectAttributes ra) {
        User user = currentUser(session);
        gymService.clearUserTrainingData(user);
        ra.addFlashAttribute("toastMsg", "🧹 已清空所有测试训练记录与体重数据，全部肌群已恢复零数据初始状态！");
        return "redirect:/home";
    }

    /**
     * 2. 沉浸式训练打卡台（支持“自由自选动作模式”与“按计划模板加载模式”，并可随时增删动作）
     */
    @GetMapping("/workout")
    public String workout(
            @RequestParam(required = false) Long routineId,
            @RequestParam(required = false, defaultValue = "") String mode,
            @RequestParam(required = false) String addExId,
            HttpSession session,
            Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "workout");

        List<Routine> routines = routineRepo.findByUserIdOrderBySortOrderAscIdAsc(user.getId());
        boolean freeMode = "free".equalsIgnoreCase(mode) || (routineId == null && addExId != null);

        Routine activeRoutine = null;
        if (!freeMode) {
            if (routineId != null) {
                activeRoutine = routines.stream().filter(r -> r.getId().equals(routineId)).findFirst().orElse(null);
            }
            if (activeRoutine == null && !routines.isEmpty()) {
                activeRoutine = routines.get(0);
            }
        }

        List<GymService.WorkoutExerciseCard> cards = new ArrayList<>();
        if (activeRoutine != null) {
            cards.addAll(gymService.buildWorkoutCards(user, activeRoutine));
        }
        if (addExId != null && !addExId.isBlank()) {
            exerciseRepo.findById(addExId.trim()).ifPresent(ex -> {
                boolean exists = cards.stream().anyMatch(c -> c.exercise().getId().equals(ex.getId()));
                if (!exists) {
                    cards.add(gymService.buildSingleExerciseCard(user, ex));
                }
            });
        }

        List<BodyMetric> metrics = bodyMetricRepo.findByUserIdOrderByRecordedDateDesc(user.getId());
        Double currentBw = metrics.isEmpty() ? null : metrics.get(0).getWeightKg();

        List<Exercise> allExercises = exerciseRepo.findAll();
        Map<String, String> muscleFilters = new LinkedHashMap<>();
        for (Exercise e : allExercises) {
            muscleFilters.putIfAbsent(e.getPrimaryMuscle(), e.getPrimaryMuscleZh());
        }

        model.addAttribute("freeMode", freeMode);
        model.addAttribute("routines", routines);
        model.addAttribute("activeRoutine", activeRoutine);
        model.addAttribute("cards", cards);
        model.addAttribute("currentBw", currentBw);
        model.addAttribute("allExercises", allExercises);
        model.addAttribute("muscleFilters", muscleFilters);

        return "workout";
    }

    /**
     * 动态获取单个自选动作的训练卡片数据 JSON（供训练台前端免刷新即时添加任意自选动作）
     */
    @GetMapping("/api/workout-exercise-card")
    @ResponseBody
    public Map<String, Object> getExerciseCardJson(
            @RequestParam String exId,
            HttpSession session) {
        User user = currentUser(session);
        Exercise ex = exerciseRepo.findById(exId).orElseThrow();
        GymService.WorkoutExerciseCard card = gymService.buildSingleExerciseCard(user, ex);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", ex.getId());
        res.put("nameZh", ex.getNameZh());
        res.put("primaryMuscleZh", ex.getPrimaryMuscleZh());
        res.put("equipment", ex.getEquipment());
        res.put("equipmentZh", ex.getEquipmentZh());
        res.put("stillUrl", ex.stillUrl(user.getBodyFigure()));
        res.put("clipUrl", ex.clipUrl(user.getBodyFigure()));
        res.put("targetSets", card.targetSets());
        res.put("repMin", card.repMin());
        res.put("repMax", card.repMax());
        res.put("restSeconds", card.restSeconds());
        res.put("historicalBest1Rm", card.historicalBest1Rm());
        res.put("recommendedWeightKg", card.prescription().recommendedWeightKg());
        res.put("recommendedReps", card.prescription().recommendedReps());
        res.put("reasonBadge", card.prescription().reasonBadge());
        res.put("badgeStyle", card.prescription().badgeStyle());
        res.put("plateSummary", card.platePlan().summaryText());
        res.put("perSidePlates", card.platePlan().perSidePlates());
        return res;
    }

    @PostMapping("/workout/save")
    public String saveWorkout(
            @RequestParam String routineName,
            @RequestParam(defaultValue = "50") int durationMinutes,
            @RequestParam(required = false) Double bodyWeightKg,
            @RequestParam(required = false) String note,
            @RequestParam(name = "exerciseId", required = false) List<String> exerciseIds,
            @RequestParam(name = "weightKg", required = false) List<Double> weights,
            @RequestParam(name = "reps", required = false) List<Integer> repsList,
            @RequestParam(name = "rir", required = false) List<Integer> rirs,
            @RequestParam(name = "setType", required = false) List<String> setTypes,
            HttpSession session,
            RedirectAttributes ra) {
        User user = currentUser(session);
        WorkoutLog saved = gymService.recordWorkout(
                user, routineName, durationMinutes, bodyWeightKg, note,
                exerciseIds, weights, repsList, rirs, setTypes
        );
        long prCount = saved.getSets().stream().filter(WorkoutSetLog::isPrRecord).count();
        String msg = String.format("🎉 训练已完成！共记录 %d 组，总容量 %.0f kg", saved.getTotalSets(), saved.getTotalVolumeKg());
        if (prCount > 0) {
            msg += String.format("，并打破 %d 项个人 1RM 力量纪录 🏆！", prCount);
        }
        ra.addFlashAttribute("toastMsg", msg);
        return "redirect:/home";
    }

    /**
     * 实时杠铃片分解计算 JSON 接口（供训练台点击任意重量时动态展示每侧挂片）
     */
    @GetMapping("/api/plate-calc")
    @ResponseBody
    public PlateCalculator.PlatePlan plateCalc(
            @RequestParam double weight,
            HttpSession session) {
        User user = currentUser(session);
        return plateCalculator.calculate(weight, user.getBarWeightKg());
    }

    /**
     * 3. 原版动图动作图谱库（支持按肌群、器械、关键字检索，点击播放 clip/*.mp4 连贯动图）
     */
    @GetMapping("/exercises")
    public String exercises(
            @RequestParam(required = false, defaultValue = "") String muscle,
            @RequestParam(required = false, defaultValue = "") String equipment,
            @RequestParam(required = false, defaultValue = "") String q,
            HttpSession session,
            Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "exercises");

        List<Exercise> all = exerciseRepo.findAll();
        String qLower = q.trim().toLowerCase();

        List<Exercise> filtered = all.stream().filter(ex -> {
            if (!muscle.isBlank() && !ex.getPrimaryMuscle().equalsIgnoreCase(muscle)) return false;
            if (!equipment.isBlank() && !ex.getEquipment().equalsIgnoreCase(equipment)) return false;
            if (!qLower.isEmpty()) {
                boolean matchName = ex.getNameZh().toLowerCase().contains(qLower)
                        || ex.getNameEn().toLowerCase().contains(qLower)
                        || ex.getPrimaryMuscleZh().toLowerCase().contains(qLower)
                        || ex.getEquipmentZh().toLowerCase().contains(qLower);
                if (!matchName) return false;
            }
            return true;
        }).toList();

        List<WorkoutLog> logs = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        Map<String, Double> best1RmMap = gymService.computeBest1RmByExercise(user, logs);

        // 统计各肌群与器械筛选项
        Map<String, String> muscleFilters = new LinkedHashMap<>();
        for (Exercise e : all) {
            muscleFilters.putIfAbsent(e.getPrimaryMuscle(), e.getPrimaryMuscleZh());
        }
        Map<String, String> eqFilters = new LinkedHashMap<>();
        for (Exercise e : all) {
            eqFilters.putIfAbsent(e.getEquipment(), e.getEquipmentZh());
        }

        model.addAttribute("exercises", filtered);
        model.addAttribute("totalCount", all.size());
        model.addAttribute("best1RmMap", best1RmMap);
        model.addAttribute("muscleFilters", muscleFilters);
        model.addAttribute("eqFilters", eqFilters);
        model.addAttribute("selectedMuscle", muscle);
        model.addAttribute("selectedEq", equipment);
        model.addAttribute("searchQuery", q);

        return "exercises";
    }

    /**
     * 4. 训练计划编排（Routine 管理）
     */
    @GetMapping("/routines")
    public String routines(HttpSession session, Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "routines");

        List<Routine> routines = routineRepo.findByUserIdOrderBySortOrderAscIdAsc(user.getId());
        model.addAttribute("routines", routines);
        model.addAttribute("allExercises", exerciseRepo.findAll());

        return "routines";
    }

    @PostMapping("/routines/create")
    public String createRoutine(
            @RequestParam String name,
            @RequestParam String dayLabel,
            @RequestParam(defaultValue = "DOUBLE") String progressionPolicy,
            HttpSession session,
            RedirectAttributes ra) {
        User user = currentUser(session);
        int count = routineRepo.findByUserIdOrderBySortOrderAscIdAsc(user.getId()).size();
        Routine r = new Routine(user.getId(), name.trim(), dayLabel.trim(), progressionPolicy, count + 1);
        routineRepo.save(r);
        ra.addFlashAttribute("toastMsg", "已新建训练计划：" + name);
        return "redirect:/routines";
    }

    @PostMapping("/routines/{id}/add-item")
    public String addRoutineItem(
            @PathVariable Long id,
            @RequestParam String exerciseId,
            @RequestParam(defaultValue = "20.0") double targetWeightKg,
            @RequestParam(defaultValue = "3") int targetSets,
            @RequestParam(defaultValue = "10") int targetReps,
            @RequestParam(defaultValue = "2.5") double incrementKg,
            @RequestParam(defaultValue = "90") int restSeconds,
            RedirectAttributes ra) {
        Routine r = routineRepo.findById(id).orElseThrow();
        Exercise ex = exerciseRepo.findById(exerciseId).orElseThrow();
        int order = r.getItems().size() + 1;
        r.addItem(new RoutineItem(ex, targetWeightKg, targetSets, targetReps, targetReps, incrementKg, restSeconds, order, "MAIN"));
        routineRepo.save(r);
        ra.addFlashAttribute("toastMsg", String.format("已向计划中添加动作：%s（%.1f kg · %d 组 × %d 次）", ex.getNameZh(), targetWeightKg, targetSets, targetReps));
        return "redirect:/routines";
    }

    @PostMapping("/routines/{routineId}/remove-item/{itemId}")
    public String removeRoutineItem(
            @PathVariable Long routineId,
            @PathVariable Long itemId,
            RedirectAttributes ra) {
        Routine r = routineRepo.findById(routineId).orElseThrow();
        r.getItems().removeIf(i -> i.getId().equals(itemId));
        routineRepo.save(r);
        ra.addFlashAttribute("toastMsg", "已移除该动作");
        return "redirect:/routines";
    }

    @PostMapping("/routines/{id}/update")
    public String updateRoutine(
            @PathVariable Long id,
            @RequestParam String name,
            @RequestParam String dayLabel,
            @RequestParam(defaultValue = "DOUBLE") String progressionPolicy,
            RedirectAttributes ra) {
        Routine r = routineRepo.findById(id).orElseThrow();
        if (name != null && !name.isBlank()) r.setName(name.trim());
        if (dayLabel != null && !dayLabel.isBlank()) r.setDayLabel(dayLabel.trim());
        if (progressionPolicy != null && !progressionPolicy.isBlank()) r.setProgressionPolicy(progressionPolicy.trim());
        routineRepo.save(r);
        ra.addFlashAttribute("toastMsg", "已更新训练计划：" + r.getName());
        return "redirect:/routines";
    }

    @PostMapping("/routines/{id}/delete")
    public String deleteRoutine(@PathVariable Long id, RedirectAttributes ra) {
        routineRepo.deleteById(id);
        ra.addFlashAttribute("toastMsg", "已删除该训练计划");
        return "redirect:/routines";
    }

    /**
     * 5. 1RM 力量走势与体重数据统计中心
     */
    @GetMapping("/stats")
    public String stats(
            @RequestParam(required = false, defaultValue = "0025") String exId,
            HttpSession session,
            Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "stats");

        Exercise selectedEx = exerciseRepo.findById(exId)
                .orElseGet(() -> exerciseRepo.findAll().get(0));

        List<GymService.OneRmPoint> oneRmSeries = gymService.getExercise1RmSeries(user, selectedEx.getId());
        List<WorkoutLog> workouts = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        Map<String, Double> best1RmMap = gymService.computeBest1RmByExercise(user, workouts);

        List<BodyMetric> bodyMetricsAsc = bodyMetricRepo.findByUserIdOrderByRecordedDateAsc(user.getId());
        List<BodyMetric> bodyMetricsDesc = bodyMetricRepo.findByUserIdOrderByRecordedDateDesc(user.getId());

        model.addAttribute("selectedEx", selectedEx);
        model.addAttribute("allExercises", exerciseRepo.findAll());
        model.addAttribute("oneRmSeries", oneRmSeries);
        model.addAttribute("best1RmMap", best1RmMap);
        model.addAttribute("workouts", workouts);
        model.addAttribute("bodyMetricsAsc", bodyMetricsAsc);
        model.addAttribute("bodyMetricsDesc", bodyMetricsDesc);
        model.addAttribute("formulaName", OneRmEngine.availableFormulas().getOrDefault(user.getOneRmFormula(), "Epley"));

        return "stats";
    }

    @PostMapping("/stats/body")
    public String addBodyMetric(
            @RequestParam double weightKg,
            @RequestParam(required = false) Double bodyFatPct,
            @RequestParam(required = false) String note,
            HttpSession session,
            RedirectAttributes ra) {
        User user = currentUser(session);
        bodyMetricRepo.save(new BodyMetric(user.getId(), LocalDate.now(), weightKg, bodyFatPct,
                (note == null || note.isBlank()) ? "日常记录" : note.trim()));
        ra.addFlashAttribute("toastMsg", "已记录今日体重：" + weightKg + " kg");
        return "redirect:/stats";
    }

    /**
     * 6. 外观主题（浅色/深色 + 8色强调色 + 自定义色）与算法设置页
     */
    @GetMapping("/settings")
    public String settings(HttpSession session, Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "settings");
        model.addAttribute("formulas", OneRmEngine.availableFormulas());
        return "settings";
    }

    @PostMapping("/settings/save")
    public String saveSettings(
            @RequestParam(required = false) String displayName,
            @RequestParam(required = false) String theme,
            @RequestParam(required = false) String accent,
            @RequestParam(required = false) String bodyFigure,
            @RequestParam(required = false) String weightUnit,
            @RequestParam(required = false) String oneRmFormula,
            @RequestParam(required = false) Double barWeightKg,
            @RequestParam(required = false) String aiProvider,
            @RequestParam(required = false) String aiBaseUrl,
            @RequestParam(required = false) String aiApiKey,
            @RequestParam(required = false) String aiModel,
            HttpSession session,
            RedirectAttributes ra) {
        User user = currentUser(session);
        gymService.updateSettings(user, displayName, theme, accent, bodyFigure, weightUnit, oneRmFormula, barWeightKg);
        if (aiProvider != null) {
            gymService.updateAiSettings(user, aiProvider, aiBaseUrl, aiApiKey, aiModel);
        }
        ra.addFlashAttribute("toastMsg", "✨ 个性化外观、算法与 AI 引擎设置已实时生效！");
        return "redirect:/settings";
    }

    /**
     * 实时验证并绑定用户的 AI 大模型接口密钥
     */
    @PostMapping("/api/ai-plan/verify-key")
    @ResponseBody
    public Map<String, Object> verifyAiKey(
            @RequestParam(required = false) String apiKey,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) String baseUrl,
            HttpSession session) {
        User user = currentUser(session);
        String keyToTest = (apiKey != null && !apiKey.isBlank()) ? apiKey.trim() : user.getAiApiKey();
        String modelToTest = (model != null && !model.isBlank()) ? model.trim() : user.getAiModel();
        String urlToTest = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl.trim() : user.getAiBaseUrl();
        Map<String, Object> res = llmCoachClient.verifyKeyConnectivity(keyToTest, modelToTest, urlToTest);
        if (Boolean.TRUE.equals(res.get("ok")) && keyToTest != null && !keyToTest.isBlank()) {
            String resolvedModel = (String) res.get("model");
            String resolvedUrl = (String) res.get("baseUrl");
            gymService.updateAiSettings(user, "cloud", resolvedUrl, keyToTest, resolvedModel);
        }
        return res;
    }

    /**
     * 顶部/设置页快捷切换浅色/深色或强调色接口
     */
    @PostMapping("/settings/quick-theme")
    public String quickTheme(
            @RequestParam(required = false) String theme,
            @RequestParam(required = false) String accent,
            @RequestParam(defaultValue = "/home") String redirectUrl,
            HttpSession session) {
        User user = currentUser(session);
        gymService.updateSettings(user, null, theme, accent, null, null, null, null);
        return "redirect:" + redirectUrl;
    }

    /**
     * 7. 5 步引导式 AI 智能计划生成向导页（1 伤痛 -> 2 场景 -> 3 预设 -> 4 动作 -> 5 设置）
     */
    @GetMapping("/ai-plan")
    public String aiPlanPage(HttpSession session, Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "ai-plan");

        List<MuscleRecoveryEngine.MuscleStatus> muscles = gymService.evaluateUserMuscleRecovery(user);
        AiPlanEngine.Step4Recommendation initialRec = aiPlanEngine.recommendForStep4(
                exerciseRepo.findAll(), muscles, List.of(), "gym", "recovery", user.getBodyFigure()
        );

        model.addAttribute("initialRec", initialRec);
        model.addAttribute("muscles", muscles);
        return "ai-plan";
    }

    /**
     * 动态根据第 1~3 步（伤痛、训练场景、预设目标）实时返回第 4 步【热身动作】与【正式训练动作】候选列表 JSON
     */
    @GetMapping("/api/ai-plan/recommend")
    @ResponseBody
    public AiPlanEngine.Step4Recommendation recommendAiPlanExercises(
            @RequestParam(required = false) List<String> injuries,
            @RequestParam(defaultValue = "gym") String scene,
            @RequestParam(defaultValue = "recovery") String preset,
            HttpSession session) {
        User user = currentUser(session);
        List<MuscleRecoveryEngine.MuscleStatus> muscles = gymService.evaluateUserMuscleRecovery(user);
        return aiPlanEngine.recommendForStep4(
                exerciseRepo.findAll(), muscles, injuries, scene, preset, user.getBodyFigure()
        );
    }

    /**
     * 第 5 步点击【生成计划】后：保存完整训练计划（含热身动作与正式动作、重点部位强化及 AI 教练叮嘱）
     */
    @PostMapping("/ai-plan/save")
    public String saveAiPlan(
            @RequestParam(name = "injuries", required = false) List<String> injuries,
            @RequestParam(defaultValue = "gym") String scene,
            @RequestParam(defaultValue = "recovery") String preset,
            @RequestParam(name = "warmupIds", required = false) List<String> warmupIds,
            @RequestParam(name = "mainIds", required = false) List<String> mainIds,
            @RequestParam(defaultValue = "muscle") String goal,
            @RequestParam(defaultValue = "4") int daysPerWeek,
            @RequestParam(name = "focusParts", required = false) List<String> focusParts,
            @RequestParam(required = false) String customPlanName,
            @RequestParam(defaultValue = "false") boolean startNow,
            HttpSession session,
            RedirectAttributes ra) {
        User user = currentUser(session);
        Routine created = gymService.createAiSmartRoutine(
                user, injuries, scene, preset, warmupIds, mainIds, goal, daysPerWeek, focusParts, customPlanName
        );
        long warmupCnt = created.getItems().stream().filter(RoutineItem::isWarmupItem).count();
        long mainCnt = created.getItems().size() - warmupCnt;

        ra.addFlashAttribute("toastMsg", String.format(
                "✨ AI 智能计划【%s】已生成！包含 %d 个热身动作 + %d 个正式训练动作",
                created.getName(), warmupCnt, mainCnt
        ));

        if (startNow) {
            return "redirect:/workout?routineId=" + created.getId();
        }
        return "redirect:/routines";
    }

    /**
     * 第 5 步点击【生成计划】后（AJAX 无刷新模式）：生成计划并直接打开 AI 私教对话窗口
     */
    @PostMapping("/api/ai-plan/create-json")
    @ResponseBody
    public Map<String, Object> createAiPlanJson(
            @RequestParam(name = "injuries", required = false) List<String> injuries,
            @RequestParam(defaultValue = "gym") String scene,
            @RequestParam(defaultValue = "recovery") String preset,
            @RequestParam(name = "warmupIds", required = false) List<String> warmupIds,
            @RequestParam(name = "mainIds", required = false) List<String> mainIds,
            @RequestParam(defaultValue = "muscle") String goal,
            @RequestParam(defaultValue = "4") int daysPerWeek,
            @RequestParam(name = "focusParts", required = false) List<String> focusParts,
            @RequestParam(required = false) String customPlanName,
            HttpSession session) {
        User user = currentUser(session);
        Routine created = gymService.createAiSmartRoutine(
                user, injuries, scene, preset, warmupIds, mainIds, goal, daysPerWeek, focusParts, customPlanName
        );

        List<String> warmupNames = created.getItems().stream()
                .filter(RoutineItem::isWarmupItem)
                .map(i -> i.getExercise().getNameZh())
                .toList();
        List<String> mainNames = created.getItems().stream()
                .filter(i -> !i.isWarmupItem())
                .map(i -> i.getExercise().getNameZh() + "（" + i.getTargetSets() + "组×" + i.getTargetReps() + "次）")
                .toList();

        String planContext = String.format(
                "计划名称：%s；排期：%s；热身动作：%s；正式训练动作：%s",
                created.getName(),
                created.getDayLabel(),
                warmupNames.isEmpty() ? "常规热身" : String.join("、", warmupNames),
                mainNames.isEmpty() ? "复合主力动作" : String.join("、", mainNames)
        );

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("routineId", created.getId());
        res.put("routineName", created.getName());
        res.put("dayLabel", created.getDayLabel());
        res.put("coachNote", created.getCoachNote());
        res.put("warmupNames", warmupNames);
        res.put("mainNames", mainNames);
        res.put("planContext", planContext);
        res.put("cloudEnabled", llmCoachClient.isCloudLlmEnabled(user));
        res.put("currentModel", llmCoachClient.isCloudLlmEnabled(user) ? llmCoachClient.resolveModelName(user) : "内置运动科学专家引擎");
        return res;
    }

    public record AiChatRequest(
            String planContext,
            String message,
            List<Map<String, String>> history
    ) {}

    /**
     * AI 智能计划完成后的多轮私教对话接口
     */
    @PostMapping("/api/ai-coach/chat")
    @ResponseBody
    public Map<String, Object> chatWithAiCoach(
            @RequestBody AiChatRequest req,
            HttpSession session) {
        User user = currentUser(session);
        return llmCoachClient.chatWithCoach(
                user,
                req.planContext(),
                req.history(),
                req.message()
        );
    }

    /**
     * 8. 登录 / 注册 / 切换账号页
     */
    @GetMapping("/login")
    public String loginPage(HttpSession session, Model model) {
        User user = currentUser(session);
        bindCommonLayout(model, user, "settings");
        return "login";
    }

    @PostMapping("/login")
    public String doLogin(
            @RequestParam String username,
            @RequestParam(required = false) String password,
            @RequestParam(required = false) String displayName,
            @RequestParam(defaultValue = "false") boolean registerMode,
            HttpSession session,
            RedirectAttributes ra) {
        try {
            User u = gymService.loginOrRegister(username, password, displayName, registerMode);
            session.setAttribute("OPENGYM_UID", u.getId());
            ra.addFlashAttribute("toastMsg", "欢迎回来，" + u.getDisplayName() + "！");
            return "redirect:/home";
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("errorMsg", ex.getMessage());
            return "redirect:/login";
        }
    }

    /**
     * 9. 课程设计专属 IP 网段（172.18.33~172.18.52）规划与网络状态诊断 JSON 接口
     */
    @GetMapping("/api/network-info")
    @ResponseBody
    public Map<String, Object> networkInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("studentId", "08241129");
        info.put("studentName", "王子瑞");
        info.put("className", "计算机科学与技术2024-01班");
        info.put("assignedIpRange", "172.18.33~172.18.52");
        info.put("subnetMask", "255.255.255.0");
        info.put("totalSubnets", 20);
        info.put("nodes", List.of(
                Map.of("subnet", "172.18.33.0/24", "ip", "172.18.33.10", "port", 8088, "role", "Spring Boot Web 核心应用服务器"),
                Map.of("subnet", "172.18.34.0/24", "ip", "172.18.34.10", "port", 9092, "role", "H2 / MySQL 关系型数据库服务节点"),
                Map.of("subnet", "172.18.35.0/24", "ip", "172.18.35.10", "port", 65532, "role", "AI 大模型 HTTP/TLS 代理通信网关"),
                Map.of("subnet", "172.18.36.0/24~172.18.52.0/24", "ip", "172.18.36.1~172.18.52.254", "port", 0, "role", "多终端训练打卡与移动访问子网集群")
        ));
        try {
            java.net.InetAddress localHost = java.net.InetAddress.getLocalHost();
            info.put("localHostName", localHost.getHostName());
            info.put("localHostAddress", localHost.getHostAddress());
        } catch (Exception e) {
            info.put("localHostAddress", "127.0.0.1");
        }
        return info;
    }
}
