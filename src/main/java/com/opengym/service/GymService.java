package com.opengym.service;

import com.opengym.domain.AiPlanEngine;
import com.opengym.domain.MuscleRecoveryEngine;
import com.opengym.domain.OneRmEngine;
import com.opengym.domain.PlateCalculator;
import com.opengym.domain.ProgressionEngine;
import com.opengym.entity.*;
import com.opengym.repository.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 核心业务编排服务层：串联运动科学领域引擎、AI 智能计划引擎与关系型数据库
 */
@Service
public class GymService {

    private final UserRepository userRepo;
    private final ExerciseRepository exerciseRepo;
    private final RoutineRepository routineRepo;
    private final WorkoutLogRepository workoutRepo;
    private final BodyMetricRepository bodyMetricRepo;

    private final OneRmEngine oneRmEngine;
    private final MuscleRecoveryEngine recoveryEngine;
    private final ProgressionEngine progressionEngine;
    private final PlateCalculator plateCalculator;
    private final AiPlanEngine aiPlanEngine;
    private final LlmCoachClient llmCoachClient;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("MM-dd").withZone(ZoneId.systemDefault());

    public GymService(
            UserRepository userRepo,
            ExerciseRepository exerciseRepo,
            RoutineRepository routineRepo,
            WorkoutLogRepository workoutRepo,
            BodyMetricRepository bodyMetricRepo,
            OneRmEngine oneRmEngine,
            MuscleRecoveryEngine recoveryEngine,
            ProgressionEngine progressionEngine,
            PlateCalculator plateCalculator,
            AiPlanEngine aiPlanEngine,
            LlmCoachClient llmCoachClient) {
        this.userRepo = userRepo;
        this.exerciseRepo = exerciseRepo;
        this.routineRepo = routineRepo;
        this.workoutRepo = workoutRepo;
        this.bodyMetricRepo = bodyMetricRepo;
        this.oneRmEngine = oneRmEngine;
        this.recoveryEngine = recoveryEngine;
        this.progressionEngine = progressionEngine;
        this.plateCalculator = plateCalculator;
        this.aiPlanEngine = aiPlanEngine;
        this.llmCoachClient = llmCoachClient;
    }

    /**
     * 获取当前登录用户；若服务重启导致 Session 重置，优先自动恢复用户自己创建的账号（如“子瑞”），其次使用 local 默认档案
     */
    @Transactional(readOnly = true)
    public User getCurrentOrDefaultUser(Long sessionUserId) {
        if (sessionUserId != null) {
            Optional<User> found = userRepo.findById(sessionUserId);
            if (found.isPresent()) return found.get();
        }
        List<User> allUsers = userRepo.findAll();
        Optional<User> customUser = allUsers.stream()
                .filter(u -> !"local".equalsIgnoreCase(u.getUsername()) && !"demo".equalsIgnoreCase(u.getUsername()))
                .reduce((first, second) -> second);
        if (customUser.isPresent()) {
            return customUser.get();
        }
        return userRepo.findByUsername("local")
                .or(() -> userRepo.findByUsername("demo"))
                .orElseGet(() -> allUsers.stream().findFirst().orElseThrow());
    }

    @Transactional
    public User loginOrRegister(String username, String password, String displayName, boolean registerMode) {
        String cleanUser = username == null ? "" : username.trim();
        if (cleanUser.isEmpty()) throw new IllegalArgumentException("用户名不能为空");

        Optional<User> existing = userRepo.findByUsername(cleanUser);
        if (registerMode) {
            if (existing.isPresent()) {
                throw new IllegalArgumentException("该用户名已存在，请取消勾选注册直接登录");
            }
            String nick = (displayName == null || displayName.isBlank()) ? cleanUser : displayName.trim();
            User newUser = new User(cleanUser, nick, passwordEncoder.encode(password == null || password.isBlank() ? "123456" : password));
            return userRepo.save(newUser);
        } else {
            User u = existing.orElseThrow(() -> new IllegalArgumentException("该账号尚未创建，请勾选下方【创建新账号】"));
            if (password != null && !password.isBlank() && !passwordEncoder.matches(password, u.getPasswordHash())) {
                throw new IllegalArgumentException("密码不正确，请重新输入");
            }
            return u;
        }
    }

    /**
     * 计算用户全身 18 肌群的实时疲劳与恢复状态
     */
    @Transactional(readOnly = true)
    public List<MuscleRecoveryEngine.MuscleStatus> evaluateUserMuscleRecovery(User user) {
        List<WorkoutLog> workouts = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        List<MuscleRecoveryEngine.StimulusEvent> events = new ArrayList<>();

        for (WorkoutLog w : workouts) {
            for (WorkoutSetLog s : w.getSets()) {
                if (!s.isCompleted()) continue;
                Exercise ex = s.getExercise();
                List<String> secs = (ex.getSecondaryMuscles() == null || ex.getSecondaryMuscles().isBlank())
                        ? List.of()
                        : Arrays.asList(ex.getSecondaryMuscles().split(","));
                events.add(new MuscleRecoveryEngine.StimulusEvent(
                        w.getStartedAt(),
                        ex.getPrimaryMuscle(),
                        secs,
                        s.getRir() != null ? s.getRir() : 1,
                        "WARMUP".equalsIgnoreCase(s.getSetType())
                ));
            }
        }
        return recoveryEngine.evaluateAllMuscles(events, Instant.now());
    }

    /**
     * 训练台中每个动作的渐进超负荷推荐与配片卡片数据
     */
    public record WorkoutExerciseCard(
            Exercise exercise,
            double targetWeightKg,
            int targetSets,
            int repMin,
            int repMax,
            double incrementKg,
            int restSeconds,
            ProgressionEngine.Prescription prescription,
            PlateCalculator.PlatePlan platePlan,
            double historicalBest1Rm,
            boolean warmupItem
    ) {}

    /**
     * 为指定训练计划生成全套渐进超负荷处方与杠铃挂片方案
     */
    @Transactional(readOnly = true)
    public List<WorkoutExerciseCard> buildWorkoutCards(User user, Routine routine) {
        List<WorkoutLog> history = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        Map<String, Double> best1RmMap = computeBest1RmByExercise(user, history);
        List<WorkoutExerciseCard> cards = new ArrayList<>();

        for (RoutineItem item : routine.getItems()) {
            Exercise ex = item.getExercise();
            List<List<ProgressionEngine.SessionSetSummary>> recentSessions = new ArrayList<>();

            for (WorkoutLog log : history) {
                List<ProgressionEngine.SessionSetSummary> sessionSets = log.getSets().stream()
                        .filter(s -> s.getExercise().getId().equals(ex.getId()) && !"WARMUP".equalsIgnoreCase(s.getSetType()))
                        .map(s -> new ProgressionEngine.SessionSetSummary(s.getWeightKg(), s.getReps(), s.isCompleted()))
                        .toList();
                if (!sessionSets.isEmpty()) {
                    recentSessions.add(sessionSets);
                }
            }

            boolean isWarmup = item.isWarmupItem() || "warmup".equalsIgnoreCase(ex.getCategory());
            double configuredWeight = item.getTargetWeightKg();
            int configuredReps = item.getTargetReps();

            ProgressionEngine.Prescription pres = progressionEngine.prescribeNext(
                    routine.getProgressionPolicy(),
                    item.getTargetSets(),
                    item.getRepMin(),
                    item.getRepMax(),
                    item.getIncrementKg(),
                    recentSessions
            );
            if (isWarmup && recentSessions.isEmpty()) {
                pres = new ProgressionEngine.Prescription(0.0, configuredReps, "关节激活", "🔥 热身激活组", "hold");
            } else if (recentSessions.isEmpty()) {
                pres = new ProgressionEngine.Prescription(
                        configuredWeight,
                        configuredReps,
                        pres.policyNameZh(),
                        String.format("按计划配重 · %.1f kg × %d 次", configuredWeight, configuredReps),
                        "new"
                );
            } else if (!"deload".equals(pres.badgeStyle()) && configuredWeight > pres.recommendedWeightKg()) {
                pres = new ProgressionEngine.Prescription(
                        configuredWeight,
                        configuredReps,
                        pres.policyNameZh(),
                        String.format("按计划目标配重 · %.1f kg × %d 次", configuredWeight, configuredReps),
                        "hold"
                );
            }

            PlateCalculator.PlatePlan plates = plateCalculator.calculate(pres.recommendedWeightKg(), user.getBarWeightKg());
            double best1Rm = best1RmMap.getOrDefault(ex.getId(), 0.0);

            cards.add(new WorkoutExerciseCard(
                    ex,
                    configuredWeight,
                    item.getTargetSets(),
                    item.getRepMin(),
                    configuredReps,
                    item.getIncrementKg(),
                    item.getRestSeconds(),
                    pres,
                    plates,
                    best1Rm,
                    isWarmup
            ));
        }
        return cards;
    }

    /**
     * 为单个自选动作生成渐进超负荷推荐与杠铃挂片方案（支持自由自选动作训练）
     */
    @Transactional(readOnly = true)
    public WorkoutExerciseCard buildSingleExerciseCard(User user, Exercise ex) {
        List<WorkoutLog> history = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        Map<String, Double> best1RmMap = computeBest1RmByExercise(user, history);
        List<List<ProgressionEngine.SessionSetSummary>> recentSessions = new ArrayList<>();

        for (WorkoutLog log : history) {
            List<ProgressionEngine.SessionSetSummary> sessionSets = log.getSets().stream()
                    .filter(s -> s.getExercise().getId().equals(ex.getId()) && !"WARMUP".equalsIgnoreCase(s.getSetType()))
                    .map(s -> new ProgressionEngine.SessionSetSummary(s.getWeightKg(), s.getReps(), s.isCompleted()))
                    .toList();
            if (!sessionSets.isEmpty()) {
                recentSessions.add(sessionSets);
            }
        }

        boolean isWarmup = "warmup".equalsIgnoreCase(ex.getCategory());
        ProgressionEngine.Prescription pres = progressionEngine.prescribeNext(
                "DOUBLE", isWarmup ? 2 : 3, isWarmup ? 15 : 10, isWarmup ? 15 : 10, 2.5, recentSessions
        );
        if (isWarmup && recentSessions.isEmpty()) {
            pres = new ProgressionEngine.Prescription(0.0, 15, "关节激活", "🔥 热身激活组", "hold");
        }
        PlateCalculator.PlatePlan plates = plateCalculator.calculate(pres.recommendedWeightKg(), user.getBarWeightKg());
        double best1Rm = best1RmMap.getOrDefault(ex.getId(), 0.0);

        return new WorkoutExerciseCard(ex, pres.recommendedWeightKg(), isWarmup ? 2 : 3, isWarmup ? 15 : 10, isWarmup ? 15 : 10, 2.5, isWarmup ? 45 : 90, pres, plates, best1Rm, isWarmup);
    }

    /**
     * 计算每个动作的历史最高 1RM（使用用户当前选择的 1RM 公式实时重算）
     */
    @Transactional(readOnly = true)
    public Map<String, Double> computeBest1RmByExercise(User user, List<WorkoutLog> logs) {
        Map<String, Double> bestMap = new HashMap<>();
        for (WorkoutLog w : logs) {
            for (WorkoutSetLog s : w.getSets()) {
                if (!s.isCompleted() || "WARMUP".equalsIgnoreCase(s.getSetType())) continue;
                double est = oneRmEngine.estimate1RM(s.getWeightKg(), s.getReps(), user.getOneRmFormula(), s.getRir());
                String exId = s.getExercise().getId();
                if (est > bestMap.getOrDefault(exId, 0.0)) {
                    bestMap.put(exId, est);
                }
            }
        }
        return bestMap;
    }

    /**
     * 某个动作的历史 1RM 趋势数据点（供力量曲线图渲染）
     */
    public record OneRmPoint(String dateLabel, double est1Rm, double weightKg, int reps) {}

    @Transactional(readOnly = true)
    public List<OneRmPoint> getExercise1RmSeries(User user, String exerciseId) {
        List<WorkoutLog> logs = new ArrayList<>(workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId()));
        Collections.reverse(logs); // 按时间正序绘制趋势线
        List<OneRmPoint> series = new ArrayList<>();

        for (WorkoutLog w : logs) {
            double sessionBest = 0.0;
            double bestW = 0.0;
            int bestR = 0;
            for (WorkoutSetLog s : w.getSets()) {
                if (s.isCompleted() && s.getExercise().getId().equals(exerciseId) && !"WARMUP".equalsIgnoreCase(s.getSetType())) {
                    double est = oneRmEngine.estimate1RM(s.getWeightKg(), s.getReps(), user.getOneRmFormula(), s.getRir());
                    if (est > sessionBest) {
                        sessionBest = est;
                        bestW = s.getWeightKg();
                        bestR = s.getReps();
                    }
                }
            }
            if (sessionBest > 0) {
                series.add(new OneRmPoint(DATE_FMT.format(w.getStartedAt()), sessionBest, bestW, bestR));
            }
        }
        return series;
    }

    /**
     * 保存一次新的训练打卡记录，自动计算每组 1RM 并判定是否打破历史 PR
     */
    @Transactional
    public WorkoutLog recordWorkout(
            User user,
            String routineName,
            int durationMinutes,
            Double bodyWeightKg,
            String note,
            List<String> exerciseIds,
            List<Double> weights,
            List<Integer> repsList,
            List<Integer> rirs,
            List<String> setTypes) {

        List<WorkoutLog> history = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        Map<String, Double> prevBest1Rm = computeBest1RmByExercise(user, history);

        WorkoutLog log = new WorkoutLog(user.getId(), routineName, Instant.now(), durationMinutes, bodyWeightKg, note);
        Map<String, Integer> setCounterPerEx = new HashMap<>();

        if (exerciseIds != null) {
            for (int i = 0; i < exerciseIds.size(); i++) {
                String exId = exerciseIds.get(i);
                Optional<Exercise> exOpt = exerciseRepo.findById(exId);
                if (exOpt.isEmpty()) continue;

                double w = (weights != null && i < weights.size() && weights.get(i) != null) ? weights.get(i) : 20.0;
                int r = (repsList != null && i < repsList.size() && repsList.get(i) != null) ? repsList.get(i) : 8;
                int rir = (rirs != null && i < rirs.size() && rirs.get(i) != null) ? rirs.get(i) : 1;
                String st = (setTypes != null && i < setTypes.size() && setTypes.get(i) != null) ? setTypes.get(i) : "NORMAL";

                if (r <= 0) continue;

                int setNo = setCounterPerEx.getOrDefault(exId, 0) + 1;
                setCounterPerEx.put(exId, setNo);

                double est1Rm = "WARMUP".equalsIgnoreCase(st)
                        ? 0.0
                        : oneRmEngine.estimate1RM(w, r, user.getOneRmFormula(), rir);

                double prevBest = prevBest1Rm.getOrDefault(exId, 0.0);
                boolean isPr = est1Rm > 0 && est1Rm > prevBest;
                if (isPr) {
                    prevBest1Rm.put(exId, est1Rm);
                }

                WorkoutSetLog setLog = new WorkoutSetLog(exOpt.get(), setNo, st, w, r, rir, est1Rm, isPr);
                log.addSet(setLog);
            }
        }

        if (bodyWeightKg != null && bodyWeightKg > 25.0) {
            bodyMetricRepo.save(new BodyMetric(user.getId(), LocalDate.now(), bodyWeightKg, null, "训练前称重"));
        }

        return workoutRepo.save(log);
    }

    /**
     * 一键清空指定用户的所有训练打卡与身体指标记录（恢复零数据初始状态）
     */
    @Transactional
    public void clearUserTrainingData(User user) {
        List<WorkoutLog> workouts = workoutRepo.findByUserIdOrderByStartedAtDesc(user.getId());
        workoutRepo.deleteAll(workouts);
        List<BodyMetric> metrics = bodyMetricRepo.findByUserIdOrderByRecordedDateDesc(user.getId());
        bodyMetricRepo.deleteAll(metrics);
    }

    /**
     * 更新用户外观主题与算法偏好设置
     */
    @Transactional
    public User updateSettings(
            User user,
            String displayName,
            String theme,
            String accent,
            String bodyFigure,
            String weightUnit,
            String oneRmFormula,
            Double barWeightKg) {
        if (displayName != null && !displayName.isBlank()) user.setDisplayName(displayName.trim());
        if (theme != null && (theme.equals("light") || theme.equals("dark"))) user.setTheme(theme);
        if (accent != null && !accent.isBlank()) user.setAccent(accent.trim());
        if (bodyFigure != null && (bodyFigure.equals("male") || bodyFigure.equals("female"))) user.setBodyFigure(bodyFigure);
        if (weightUnit != null && (weightUnit.equals("kg") || weightUnit.equals("lb"))) user.setWeightUnit(weightUnit);
        if (oneRmFormula != null && OneRmEngine.availableFormulas().containsKey(oneRmFormula)) user.setOneRmFormula(oneRmFormula);
        if (barWeightKg != null && barWeightKg >= 5.0 && barWeightKg <= 50.0) user.setBarWeightKg(barWeightKg);
        return userRepo.save(user);
    }

    /**
     * 更新用户的 AI 引擎配置（内置运动科学引擎 / DeepSeek / 阿里云通义千问 / 自定义）
     */
    @Transactional
    public User updateAiSettings(
            User user,
            String aiProvider,
            String aiBaseUrl,
            String aiApiKey,
            String aiModel) {
        if (aiProvider != null && !aiProvider.isBlank()) {
            user.setAiProvider(aiProvider.trim());
            if ("local".equalsIgnoreCase(aiProvider.trim())) {
                // 切回本地引擎时允许清空云端密钥或保持本地离线模式
            }
        }
        if (aiBaseUrl != null) user.setAiBaseUrl(aiBaseUrl.trim());
        // 仅当用户新输入了非空密钥时才更新（防止页面不回显明文密钥时被空字符串覆盖）
        if (aiApiKey != null && !aiApiKey.isBlank()) {
            if ("CLEAR".equalsIgnoreCase(aiApiKey.trim())) {
                user.setAiApiKey("");
            } else {
                user.setAiApiKey(aiApiKey.trim());
            }
        }
        if (aiModel != null) user.setAiModel(aiModel.trim());
        return userRepo.save(user);
    }

    /**
     * 根据 5 步向导参数生成并保存完整的 AI 智能训练计划（含热身激活组 + 正式组 + 重点部位强化 + 云端/本地双引擎私教建议）
     */
    @Transactional
    public Routine createAiSmartRoutine(
            User user,
            List<String> injuries,
            String scene,
            String preset,
            List<String> warmupIds,
            List<String> mainIds,
            String goal,
            int daysPerWeek,
            List<String> focusParts,
            String customPlanName) {

        AiPlanEngine.GeneratedPlanMeta meta = aiPlanEngine.buildPlanMeta(
                injuries, scene, preset, goal, daysPerWeek, focusParts, customPlanName
        );

        List<Exercise> allExercises = exerciseRepo.findAll();
        Map<String, Exercise> exMap = new LinkedHashMap<>();
        for (Exercise e : allExercises) {
            exMap.put(e.getId(), e);
        }

        List<Exercise> pickedWarmups = new ArrayList<>();
        if (warmupIds != null) {
            for (String wid : warmupIds) {
                Exercise ex = exMap.get(wid);
                if (ex != null && !pickedWarmups.contains(ex)) {
                    pickedWarmups.add(ex);
                }
            }
        }

        List<Exercise> pickedMains = new ArrayList<>();
        if (mainIds != null) {
            for (String mid : mainIds) {
                Exercise ex = exMap.get(mid);
                if (ex != null && !pickedMains.contains(ex)) {
                    pickedMains.add(ex);
                }
            }
        }

        // 若用户在第 5 步勾选了重点训练部位，但第 4 步所选正式动作里还没有覆盖该重点部位，自动从安全候选池补入 1 个王牌动作
        if (focusParts != null && !focusParts.isEmpty()) {
            List<MuscleRecoveryEngine.MuscleStatus> statuses = evaluateUserMuscleRecovery(user);
            AiPlanEngine.Step4Recommendation rec = aiPlanEngine.recommendForStep4(
                    allExercises, statuses, injuries, scene, preset, user.getBodyFigure()
            );
            for (String part : focusParts) {
                boolean alreadyCovered = pickedMains.stream()
                        .anyMatch(e -> aiPlanEngine.isFocusMuscle(e.getPrimaryMuscle(), List.of(part)));
                if (!alreadyCovered) {
                    rec.mainExercises().stream()
                            .filter(c -> aiPlanEngine.isFocusMuscle(c.primaryMuscle(), List.of(part)))
                            .map(c -> exMap.get(c.id()))
                            .filter(Objects::nonNull)
                            .findFirst()
                            .ifPresent(pickedMains::add);
                }
            }
        }

        // 保底：若用户取消了所有正式动作，自动取推荐前 4 个
        if (pickedMains.isEmpty()) {
            List<MuscleRecoveryEngine.MuscleStatus> statuses = evaluateUserMuscleRecovery(user);
            AiPlanEngine.Step4Recommendation rec = aiPlanEngine.recommendForStep4(
                    allExercises, statuses, injuries, scene, preset, user.getBodyFigure()
            );
            for (AiPlanEngine.CandidateExercise c : rec.mainExercises().stream().limit(4).toList()) {
                Exercise ex = exMap.get(c.id());
                if (ex != null) pickedMains.add(ex);
            }
        }

        List<String> warmupNames = pickedWarmups.stream().map(Exercise::getNameZh).toList();
        List<String> mainNames = pickedMains.stream().map(Exercise::getNameZh).toList();

        // 调用双引擎（若配置了 DeepSeek/千问 Key 则请求大模型生成指导，否则使用本地专家引擎叮嘱）
        String finalCoachNote = llmCoachClient.generateCoachNoteWithFallback(
                user, injuries, scene, preset, goal, daysPerWeek, focusParts,
                warmupNames, mainNames, meta.coachNote()
        );

        int existingCount = routineRepo.findByUserIdOrderBySortOrderAscIdAsc(user.getId()).size();
        Routine routine = new Routine(user.getId(), meta.planName(), meta.dayLabel(), meta.progressionPolicy(), existingCount + 1);
        routine.setCoachNote(finalCoachNote);

        int order = 1;
        // 1. 先写入热身激活动作（WARMUP）
        for (Exercise w : pickedWarmups) {
            routine.addItem(new RoutineItem(w, 2, 12, 15, 1.0, 45, order++, "WARMUP"));
        }
        // 2. 再写入正式训练动作（MAIN，重点训练部位自动提升至 5 组）
        for (Exercise m : pickedMains) {
            boolean isFocus = aiPlanEngine.isFocusMuscle(m.getPrimaryMuscle(), focusParts);
            int sets = isFocus ? meta.focusSets() : meta.normalSets();
            double inc = "barbell".equals(m.getEquipment()) ? 2.5 : 2.0;
            routine.addItem(new RoutineItem(m, sets, meta.repMin(), meta.repMax(), inc, meta.restSeconds(), order++, "MAIN"));
        }

        return routineRepo.save(routine);
    }
}
