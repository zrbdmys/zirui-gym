package com.opengym;

import com.opengym.domain.AiPlanEngine;
import com.opengym.domain.MuscleRecoveryEngine;
import com.opengym.domain.OneRmEngine;
import com.opengym.domain.PlateCalculator;
import com.opengym.domain.ProgressionEngine;
import com.opengym.entity.Exercise;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 原版 4 大核心运动科学算法移植的 JUnit 5 单元测试验证
 */
class DomainAlgorithmsTest {

    private final OneRmEngine oneRmEngine = new OneRmEngine();
    private final MuscleRecoveryEngine recoveryEngine = new MuscleRecoveryEngine();
    private final ProgressionEngine progressionEngine = new ProgressionEngine();
    private final PlateCalculator plateCalculator = new PlateCalculator();
    private final AiPlanEngine aiPlanEngine = new AiPlanEngine();

    @Test
    void testAiPlanEngineInjuryAndSceneFilter() {
        Exercise deadlift = new Exercise();
        deadlift.setId("0032");
        deadlift.setNameZh("杠铃硬拉");
        deadlift.setPrimaryMuscle("gluteal");
        deadlift.setPrimaryMuscleZh("臀部");
        deadlift.setEquipment("barbell");
        deadlift.setEquipmentZh("杠铃");
        deadlift.setCategory("strength");

        Exercise bandPress = new Exercise();
        bandPress.setId("1254");
        bandPress.setNameZh("弹力带卧推");
        bandPress.setPrimaryMuscle("chest");
        bandPress.setPrimaryMuscleZh("胸部");
        bandPress.setEquipment("band");
        bandPress.setEquipmentZh("弹力带");
        bandPress.setCategory("strength");

        Exercise catCow = new Exercise();
        catCow.setId("1315");
        catCow.setNameZh("腰背舒缓猫式激活");
        catCow.setPrimaryMuscle("lower-back");
        catCow.setPrimaryMuscleZh("下背部");
        catCow.setEquipment("body weight");
        catCow.setEquipmentZh("自重训练");
        catCow.setCategory("warmup");

        // 腰痛应自动拦截传统大重量杠铃硬拉 (0032)
        assertTrue(aiPlanEngine.isExerciseUnsafeForInjuries(deadlift, List.of("waist")));
        assertFalse(aiPlanEngine.isExerciseUnsafeForInjuries(bandPress, List.of("waist")));

        AiPlanEngine.Step4Recommendation rec = aiPlanEngine.recommendForStep4(
                List.of(deadlift, bandPress, catCow),
                List.of(),
                List.of("waist"),
                "band",
                "push",
                "male"
        );
        assertEquals(1, rec.warmupExercises().size());
        assertEquals(1, rec.mainExercises().size());
        assertEquals("1254", rec.mainExercises().get(0).id());

        AiPlanEngine.GeneratedPlanMeta meta = aiPlanEngine.buildPlanMeta(
                List.of("waist"), "band", "push", "muscle", 5, List.of("chest", "arms"), null
        );
        assertTrue(meta.planName().contains("胸"));
        assertTrue(meta.dayLabel().contains("每周 5 练"));
        assertEquals(5, meta.focusSets());
    }

    @Test
    void testOneRmFormulasAndEnsemble() {
        // 100kg × 1 次应等于实测 100kg
        assertEquals(100.0, oneRmEngine.estimate1RM(100.0, 1, "epley", 0));

        // Epley: 100 * (1 + 6/30) = 120.0 kg
        assertEquals(120.0, oneRmEngine.estimate1RM(100.0, 6, "epley", 1));

        // Brzycki: 100 * 36 / (37 - 5) = 112.5 kg
        assertEquals(112.5, oneRmEngine.estimate1RM(100.0, 5, "brzycki", 1));

        // 7 大公式加权融合
        double weighted = oneRmEngine.estimate1RM(80.0, 8, "weighted", 1);
        assertTrue(weighted > 95.0 && weighted < 110.0);
    }

    @Test
    void testMuscleHalfLifeDecayAndStatus() {
        // 胸大肌半衰期 30 小时：经过 30 小时后衰减系数应精确等于 0.5
        assertEquals(0.5, recoveryEngine.halfLifeDecay(30.0, 30.0), 1e-6);

        Instant now = Instant.now();
        List<MuscleRecoveryEngine.StimulusEvent> events = List.of(
                new MuscleRecoveryEngine.StimulusEvent(now.minus(2, ChronoUnit.HOURS), "chest", List.of("triceps"), 0, false),
                new MuscleRecoveryEngine.StimulusEvent(now.minus(2, ChronoUnit.HOURS), "chest", List.of("triceps"), 0, false),
                new MuscleRecoveryEngine.StimulusEvent(now.minus(2, ChronoUnit.HOURS), "chest", List.of("triceps"), 0, false),
                new MuscleRecoveryEngine.StimulusEvent(now.minus(2, ChronoUnit.HOURS), "chest", List.of("triceps"), 0, false),
                new MuscleRecoveryEngine.StimulusEvent(now.minus(2, ChronoUnit.HOURS), "chest", List.of("triceps"), 0, false)
        );
        List<MuscleRecoveryEngine.MuscleStatus> statuses = recoveryEngine.evaluateAllMuscles(events, now);
        assertEquals(18, statuses.size());
        MuscleRecoveryEngine.MuscleStatus chest = statuses.stream().filter(s -> s.slug().equals("chest")).findFirst().orElseThrow();
        assertEquals("fatigued", chest.state());
    }

    @Test
    void testProgressionDoubleAndDeload() {
        // 1. 上次 3组 × 10次全部达到上限 -> 自动加重 +2.5kg
        List<ProgressionEngine.SessionSetSummary> hitSession = List.of(
                new ProgressionEngine.SessionSetSummary(77.5, 10, true),
                new ProgressionEngine.SessionSetSummary(77.5, 10, true),
                new ProgressionEngine.SessionSetSummary(77.5, 10, true)
        );
        ProgressionEngine.Prescription up = progressionEngine.prescribeNext("DOUBLE", 3, 8, 10, 2.5, List.of(hitSession));
        assertEquals(80.0, up.recommendedWeightKg());
        assertEquals("up", up.badgeStyle());

        // 2. 连续 3 次未达到最低次数 8 -> 自动触发 90% 减载 (100kg -> 90kg)
        List<ProgressionEngine.SessionSetSummary> missSession = List.of(
                new ProgressionEngine.SessionSetSummary(100.0, 6, true),
                new ProgressionEngine.SessionSetSummary(100.0, 5, true),
                new ProgressionEngine.SessionSetSummary(100.0, 5, true)
        );
        ProgressionEngine.Prescription deload = progressionEngine.prescribeNext(
                "DOUBLE", 3, 8, 10, 2.5, List.of(missSession, missSession, missSession)
        );
        assertEquals(90.0, deload.recommendedWeightKg());
        assertEquals("deload", deload.badgeStyle());
    }

    @Test
    void testPlateCalculator() {
        // 100kg 总重，20kg 空杆 -> 单侧需挂 40kg (即 25kg + 15kg)
        PlateCalculator.PlatePlan plan = plateCalculator.calculate(100.0, 20.0);
        assertEquals(100.0, plan.achievedWeightKg());
        assertEquals(2, plan.perSidePlates().size());
        assertEquals(25.0, plan.perSidePlates().get(0).weightKg());
        assertEquals(15.0, plan.perSidePlates().get(1).weightKg());
    }
}
