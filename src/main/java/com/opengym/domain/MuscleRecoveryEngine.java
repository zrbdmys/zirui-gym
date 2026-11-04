package com.opengym.domain;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 全身 18 肌群指数半衰期疲劳度与恢复状态引擎
 *
 * <p>100% 移植自原项目 {@code frontend/src/lib/recovery.js}：
 * <ul>
 *   <li>以有效力竭组数（Effective Hard Sets）作为刺激剂量（单次约 8 组达到满刺激单位 1.0）；</li>
 *   <li>主发力肌群计 1.0 权重，协同肌群计 0.4 权重；</li>
 *   <li>按肌群生理恢复速度赋予不同的指数半衰期：小肌群 24h、胸背 30h、下肢大肌群 48h；</li>
 *   <li>衰减公式：{@code 0.5 ^ (ageHours / halfLifeHours)}；</li>
 *   <li>恢复分桶：疲劳度 &lt; 25% 为充沛 (READY)，25%~50% 为恢复中 (RECOVERING)，&gt; 50% 为疲劳 (FATIGUED)。</li>
 * </ul>
 */
@Component
public class MuscleRecoveryEngine {

    /** 单次训练达到 1.0 满疲劳单位所需的标准有效组数 */
    public static final double FATIGUE_SETS_PER_UNIT = 8.0;

    /** 单次训练单肌群有效组数上限（超过 12 组属于垃圾容量，不无限延长恢复时间） */
    public static final double FATIGUE_MAX_SETS_PER_SESSION = 12.0;

    /** 全身 18 肌群中英文名称映射（与原版 SVG 解剖图 path key 完全对应） */
    public static final Map<String, String> MUSCLE_NAMES_ZH = new LinkedHashMap<>();

    /** 各肌群疲劳衰减半衰期（小时） */
    public static final Map<String, Double> HALF_LIFE_HOURS = new LinkedHashMap<>();

    static {
        MUSCLE_NAMES_ZH.put("chest", "胸大肌");
        MUSCLE_NAMES_ZH.put("upper-back", "上背/背阔肌");
        MUSCLE_NAMES_ZH.put("deltoids", "肩部三角肌");
        MUSCLE_NAMES_ZH.put("biceps", "肱二头肌");
        MUSCLE_NAMES_ZH.put("triceps", "肱三头肌");
        MUSCLE_NAMES_ZH.put("quadriceps", "股四头肌");
        MUSCLE_NAMES_ZH.put("hamstring", "腘绳肌");
        MUSCLE_NAMES_ZH.put("gluteal", "臀大肌");
        MUSCLE_NAMES_ZH.put("abs", "腹直肌");
        MUSCLE_NAMES_ZH.put("calves", "小腿三头肌");
        MUSCLE_NAMES_ZH.put("lower-back", "下背/竖脊肌");
        MUSCLE_NAMES_ZH.put("trapezius", "斜方肌");
        MUSCLE_NAMES_ZH.put("forearm", "前臂肌群");
        MUSCLE_NAMES_ZH.put("obliques", "腹外斜肌");
        MUSCLE_NAMES_ZH.put("adductors", "大腿内收肌");
        MUSCLE_NAMES_ZH.put("hip-flexors", "髋屈肌");
        MUSCLE_NAMES_ZH.put("serratus", "前锯肌");
        MUSCLE_NAMES_ZH.put("tibialis", "胫骨前肌");

        // 24h 快恢复通道（手臂、肩部、核心小肌群）
        HALF_LIFE_HOURS.put("deltoids", 24.0);
        HALF_LIFE_HOURS.put("biceps", 24.0);
        HALF_LIFE_HOURS.put("triceps", 24.0);
        HALF_LIFE_HOURS.put("forearm", 24.0);
        HALF_LIFE_HOURS.put("abs", 24.0);
        HALF_LIFE_HOURS.put("obliques", 24.0);
        HALF_LIFE_HOURS.put("serratus", 24.0);
        HALF_LIFE_HOURS.put("hip-flexors", 24.0);
        HALF_LIFE_HOURS.put("tibialis", 24.0);

        // 30h 中速恢复通道（胸、上背、斜方肌）
        HALF_LIFE_HOURS.put("chest", 30.0);
        HALF_LIFE_HOURS.put("upper-back", 30.0);
        HALF_LIFE_HOURS.put("trapezius", 30.0);

        // 48h 慢速恢复通道（下肢大肌群、下背部）
        HALF_LIFE_HOURS.put("quadriceps", 48.0);
        HALF_LIFE_HOURS.put("hamstring", 48.0);
        HALF_LIFE_HOURS.put("gluteal", 48.0);
        HALF_LIFE_HOURS.put("lower-back", 48.0);
        HALF_LIFE_HOURS.put("adductors", 48.0);
        HALF_LIFE_HOURS.put("calves", 48.0);
    }

    /**
     * 单个训练组对肌群的刺激输入记录
     */
    public record StimulusEvent(
            Instant workoutTime,
            String primaryMuscle,
            List<String> secondaryMuscles,
            int rir,
            boolean warmup
    ) {}

    /**
     * 单个肌群的恢复计算结果（供首页看板与 SVG 热力图直接渲染）
     */
    public record MuscleStatus(
            String slug,
            String nameZh,
            double fatigueScore,    // 0.0 ~ 1.0 (越高越疲劳)
            int recoveryPct,        // 0 ~ 100% (100% 表示满血充沛)
            int fatiguePct,         // 0 ~ 100% (疲劳度百分比)
            String state,           // "ready" | "recovering" | "fatigued"
            String stateLabelZh,    // "状态充沛" | "恢复中" | "深度疲劳"
            String heatColor,       // SVG 肌肉块着色色值
            int halfLifeHours       // 该肌群半衰期
    ) {}

    /**
     * 指数衰减函数：0.5 ^ (ageHours / halfLifeHours)
     */
    public double halfLifeDecay(double ageHours, double halfLifeHours) {
        if (ageHours < 0 || ageHours > 30 * 24) return 0.0;
        return Math.pow(0.5, ageHours / halfLifeHours);
    }

    /**
     * 根据 RIR（保留次数）计算该组的有效刺激权重（对应原版 effortFactor）
     * 力竭或接近力竭 (RIR 0~2) 权重为 1.0；远离力竭最低保留 0.3
     */
    public double rirWeight(int rir) {
        if (rir <= 2) return 1.0;
        if (rir == 3) return 0.80;
        if (rir == 4) return 0.60;
        return 0.35;
    }

    /**
     * 计算全身 18 肌群的实时疲劳与恢复状态列表
     */
    public List<MuscleStatus> evaluateAllMuscles(List<StimulusEvent> events, Instant now) {
        Map<String, Double> rawFatigue = new LinkedHashMap<>();
        Map<String, Integer> stimCount = new LinkedHashMap<>();
        for (String slug : MUSCLE_NAMES_ZH.keySet()) {
            rawFatigue.put(slug, 0.0);
            stimCount.put(slug, 0);
        }

        for (StimulusEvent ev : events) {
            if (ev.warmup() || ev.workoutTime() == null) continue;
            double ageHours = Duration.between(ev.workoutTime(), now).toMinutes() / 60.0;
            if (ageHours < 0 || ageHours > 30 * 24) continue;

            double setEffort = rirWeight(ev.rir());

            // 主发力肌群权重 1.0
            if (ev.primaryMuscle() != null && rawFatigue.containsKey(ev.primaryMuscle())) {
                double hl = HALF_LIFE_HOURS.getOrDefault(ev.primaryMuscle(), 30.0);
                double decay = halfLifeDecay(ageHours, hl);
                double add = (setEffort * 1.0 / FATIGUE_SETS_PER_UNIT) * decay;
                rawFatigue.put(ev.primaryMuscle(), rawFatigue.get(ev.primaryMuscle()) + add);
                stimCount.put(ev.primaryMuscle(), stimCount.get(ev.primaryMuscle()) + 1);
            }

            // 协同发力肌群权重 0.4
            if (ev.secondaryMuscles() != null) {
                for (String sec : ev.secondaryMuscles()) {
                    String s = sec.trim();
                    if (!s.isEmpty() && rawFatigue.containsKey(s)) {
                        double hl = HALF_LIFE_HOURS.getOrDefault(s, 30.0);
                        double decay = halfLifeDecay(ageHours, hl);
                        double add = (setEffort * 0.4 / FATIGUE_SETS_PER_UNIT) * decay;
                        rawFatigue.put(s, rawFatigue.get(s) + add);
                        stimCount.put(s, stimCount.get(s) + 1);
                    }
                }
            }
        }

        List<MuscleStatus> result = new ArrayList<>();
        for (Map.Entry<String, String> entry : MUSCLE_NAMES_ZH.entrySet()) {
            String slug = entry.getKey();
            String nameZh = entry.getValue();
            int hits = stimCount.getOrDefault(slug, 0);
            int hl = HALF_LIFE_HOURS.getOrDefault(slug, 30.0).intValue();

            // 若该肌群尚未录入任何训练数据，则不显示虚假恢复百分比，保持初始未训练状态
            if (hits == 0) {
                result.add(new MuscleStatus(
                        slug, nameZh, 0.0, 0, 0,
                        "untrained", "未录入数据", "var(--body-base)", hl
                ));
                continue;
            }

            double score = Math.min(1.0, rawFatigue.getOrDefault(slug, 0.0));
            int fatiguePct = (int) Math.round(score * 100);
            int recoveryPct = Math.max(0, 100 - fatiguePct);

            String state;
            String stateLabelZh;
            String heatColor;
            if (score < 0.25) {
                state = "ready";
                stateLabelZh = "充沛可练";
                heatColor = "#34c759"; // 清爽绿
            } else if (score <= 0.50) {
                state = "recovering";
                stateLabelZh = "恢复中";
                heatColor = "#ff9500"; // 活力橙
            } else {
                state = "fatigued";
                stateLabelZh = "深度疲劳";
                heatColor = "#ff3b30"; // 警示红
            }

            result.add(new MuscleStatus(slug, nameZh, score, recoveryPct, fatiguePct, state, stateLabelZh, heatColor, hl));
        }
        return result;
    }
}
