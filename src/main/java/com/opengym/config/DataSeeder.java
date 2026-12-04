package com.opengym.config;

import com.opengym.domain.OneRmEngine;
import com.opengym.entity.*;
import com.opengym.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 系统启动种子数据初始化器：
 * 1. 自动导入 100 个精选全身动作（含原版 still 静图与 clip 动图映射）；
 * 2. 创建默认清爽浅色主题演示账号 demo；
 * 3. 创建经典的【推/拉/腿 PPL 三分化】训练计划；
 * 4. 预置过去 25 天的渐进超负荷打卡记录与体重数据，开箱即享完整图表与肌肉恢复热力图。
 */
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepo;
    private final ExerciseRepository exerciseRepo;
    private final RoutineRepository routineRepo;
    private final WorkoutLogRepository workoutRepo;
    private final BodyMetricRepository bodyMetricRepo;
    private final OneRmEngine oneRmEngine;
    private final JsonMapper jsonMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public DataSeeder(
            UserRepository userRepo,
            ExerciseRepository exerciseRepo,
            RoutineRepository routineRepo,
            WorkoutLogRepository workoutRepo,
            BodyMetricRepository bodyMetricRepo,
            OneRmEngine oneRmEngine,
            JsonMapper jsonMapper) {
        this.userRepo = userRepo;
        this.exerciseRepo = exerciseRepo;
        this.routineRepo = routineRepo;
        this.workoutRepo = workoutRepo;
        this.bodyMetricRepo = bodyMetricRepo;
        this.oneRmEngine = oneRmEngine;
        this.jsonMapper = jsonMapper;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        seedExercisesIfNeeded();
        User defaultUser = seedLocalProfileIfNeeded();
        for (User u : userRepo.findAll()) {
            ensureDefaultPplRoutinesForUser(u);
        }
        log.info("========================================================================");
        log.info("  《子瑞GYM》纯 Java 全栈版已就绪！请访问: http://localhost:8088/home");
        log.info("========================================================================");
    }

    private void seedExercisesIfNeeded() throws Exception {
        ClassPathResource res = new ClassPathResource("exercises-seed.json");
        try (InputStream is = res.getInputStream()) {
            JsonNode arr = jsonMapper.readTree(is);
            if (exerciseRepo.count() >= arr.size()) {
                return;
            }
            List<Exercise> toSave = new ArrayList<>();
            for (JsonNode n : arr) {
                Exercise ex = new Exercise();
                ex.setId(n.path("id").asString());
                ex.setFemaleId(n.path("femaleId").asString(ex.getId()));
                ex.setNameZh(n.path("nameZh").asString());
                ex.setNameEn(n.path("nameEn").asString());
                ex.setPrimaryMuscle(n.path("primaryMuscle").asString());
                ex.setPrimaryMuscleZh(n.path("primaryMuscleZh").asString());
                ex.setSecondaryMuscles(n.path("secondaryMuscles").asString(""));
                ex.setSecondaryMusclesZh(n.path("secondaryMusclesZh").asString(""));
                ex.setEquipment(n.path("equipment").asString("barbell"));
                ex.setEquipmentZh(n.path("equipmentZh").asString("杠铃"));
                ex.setCategory(n.path("category").asString("strength"));
                ex.setDescriptionZh(n.path("descriptionZh").asString(""));

                List<String> steps = new ArrayList<>();
                JsonNode instrArr = n.get("instructionsZh");
                if (instrArr != null && instrArr.isArray()) {
                    for (JsonNode s : instrArr) {
                        steps.add(s.asString());
                    }
                }
                ex.setInstructionsText(String.join("||", steps));
                toSave.add(ex);
            }
            exerciseRepo.saveAll(toSave);
            log.info("已同步 {} 个原版动作图谱（含静图与连贯演示动图）", toSave.size());
        }
    }

    private User seedLocalProfileIfNeeded() {
        Optional<User> localOpt = userRepo.findByUsername("local");
        if (localOpt.isPresent()) {
            return localOpt.get();
        }
        // 兼容旧库平滑迁移：若存在旧版 demo 档案则直接转为免登录 local 档案并保留用户的个性化与 API 配置
        Optional<User> oldDemo = userRepo.findByUsername("demo");
        if (oldDemo.isPresent()) {
            User u = oldDemo.get();
            u.setUsername("local");
            if (u.getDisplayName() == null || u.getDisplayName().contains("Alex") || "demo".equals(u.getDisplayName())) {
                u.setDisplayName("健身训练者");
            }
            return userRepo.save(u);
        }
        User u = new User("local", "健身训练者", passwordEncoder.encode("local"));
        u.setTheme("light");
        u.setAccent("sky");
        u.setBodyFigure("male");
        u.setWeightUnit("kg");
        u.setOneRmFormula("epley");
        u.setBarWeightKg(20.0);
        return userRepo.save(u);
    }

    private Exercise findExOrFirst(String id, String fallbackMuscle) {
        Optional<Exercise> byId = exerciseRepo.findById(id);
        if (byId.isPresent()) return byId.get();
        List<Exercise> byMuscle = exerciseRepo.findByPrimaryMuscleOrderByIdAsc(fallbackMuscle);
        if (!byMuscle.isEmpty()) return byMuscle.get(0);
        return exerciseRepo.findAll().get(0);
    }

    @Transactional
    public void ensureDefaultPplRoutinesForUser(User user) {
        List<Routine> existing = routineRepo.findByUserIdOrderBySortOrderAscIdAsc(user.getId());
        // 清理没有添加任何动作的空白测试计划（例如只有名字没有动作的空壳计划）以及旧版未升级命名的默认计划
        List<Routine> toRemove = existing.stream()
                .filter(r -> r.getItems() == null || r.getItems().isEmpty()
                        || "推类日 · 胸肩三头强化".equals(r.getName())
                        || "拉类日 · 背阔厚度与二头".equals(r.getName())
                        || "下肢日 · 臀腿力量轰炸".equals(r.getName()))
                .toList();
        if (!toRemove.isEmpty()) {
            routineRepo.deleteAll(toRemove);
            existing = routineRepo.findByUserIdOrderBySortOrderAscIdAsc(user.getId());
        }

        boolean hasPush = existing.stream().anyMatch(r -> r.getName() != null && r.getName().startsWith("推 ·"));
        boolean hasPull = existing.stream().anyMatch(r -> r.getName() != null && r.getName().startsWith("拉 ·"));
        boolean hasLegs = existing.stream().anyMatch(r -> r.getName() != null && r.getName().startsWith("蹲 ·"));
        if (hasPush && hasPull && hasLegs) {
            return;
        }

        Exercise bench = findExOrFirst("0025", "chest");
        Exercise inclineDb = findExOrFirst("0314", "chest");
        Exercise ohp = findExOrFirst("0091", "deltoids");
        Exercise latRaise = findExOrFirst("0334", "deltoids");
        Exercise pushdown = findExOrFirst("0201", "triceps");

        Exercise pulldown = findExOrFirst("0150", "upper-back");
        Exercise bbRow = findExOrFirst("0027", "upper-back");
        Exercise cableRow = findExOrFirst("0198", "upper-back");
        Exercise bbCurl = findExOrFirst("0031", "biceps");
        Exercise hammerCurl = findExOrFirst("0312", "biceps");

        Exercise squat = findExOrFirst("0043", "quadriceps");
        Exercise rdl = findExOrFirst("0085", "hamstring");
        Exercise legPress = findExOrFirst("0585", "quadriceps");
        Exercise hipThrust = findExOrFirst("0046", "gluteal");
        Exercise calfRaise = findExOrFirst("0413", "calves");

        // 1. 推（胸 · 肩 · 三头）
        if (!hasPush) {
            Routine push = new Routine(user.getId(), "推 · 胸部与肩三头训练", "推日 · 胸主项", "DOUBLE", 1);
            push.addItem(new RoutineItem(bench, 60.0, 4, 10, 10, 2.5, 120, 1, "MAIN"));
            push.addItem(new RoutineItem(inclineDb, 20.0, 4, 10, 10, 2.0, 90, 2, "MAIN"));
            push.addItem(new RoutineItem(ohp, 35.0, 3, 10, 10, 2.5, 120, 3, "MAIN"));
            push.addItem(new RoutineItem(latRaise, 8.0, 4, 12, 12, 1.0, 60, 4, "MAIN"));
            push.addItem(new RoutineItem(pushdown, 25.0, 3, 12, 12, 2.5, 60, 5, "MAIN"));
            routineRepo.save(push);
        }

        // 2. 拉（背 · 后束 · 二头）
        if (!hasPull) {
            Routine pull = new Routine(user.getId(), "拉 · 背部与二头肌训练", "拉日 · 背主项", "DOUBLE", 2);
            pull.addItem(new RoutineItem(pulldown, 50.0, 4, 10, 10, 2.5, 90, 1, "MAIN"));
            pull.addItem(new RoutineItem(bbRow, 55.0, 4, 10, 10, 2.5, 120, 2, "MAIN"));
            pull.addItem(new RoutineItem(cableRow, 45.0, 3, 12, 12, 2.5, 90, 3, "MAIN"));
            pull.addItem(new RoutineItem(bbCurl, 25.0, 3, 10, 10, 2.0, 60, 4, "MAIN"));
            pull.addItem(new RoutineItem(hammerCurl, 12.0, 3, 12, 12, 2.0, 60, 5, "MAIN"));
            routineRepo.save(pull);
        }

        // 3. 蹲（腿 · 臀 · 下肢）
        if (!hasLegs) {
            Routine legs = new Routine(user.getId(), "蹲 · 腿部与臀部下肢训练", "蹲日 · 腿主项", "LINEAR", 3);
            legs.addItem(new RoutineItem(squat, 70.0, 4, 8, 8, 2.5, 150, 1, "MAIN"));
            legs.addItem(new RoutineItem(rdl, 65.0, 4, 10, 10, 2.5, 120, 2, "MAIN"));
            legs.addItem(new RoutineItem(legPress, 100.0, 4, 12, 12, 5.0, 120, 3, "MAIN"));
            legs.addItem(new RoutineItem(hipThrust, 60.0, 3, 10, 10, 5.0, 90, 4, "MAIN"));
            legs.addItem(new RoutineItem(calfRaise, 40.0, 4, 15, 15, 2.5, 60, 5, "MAIN"));
            routineRepo.save(legs);
        }
    }
}
