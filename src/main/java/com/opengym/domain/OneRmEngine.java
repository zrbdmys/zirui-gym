package com.opengym.domain;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1RM（单次极限重量）估算领域引擎
 *
 * <p>100% 移植自原项目 {@code frontend/src/lib/onerm.js}：
 * 内置 7 大经典运动科学次最大负荷估算公式 + Mike Tuchscherer RIR 百分比表 + 衰减加权融合模型（Weighted Ensemble）。
 */
@Component
public class OneRmEngine {

    /** 单一公式有效估算次数上限（超过 12 次主要反映肌耐力而非极限力量） */
    public static final int REP_CAP = 12;

    /** 加权融合公式有效估算次数上限 */
    public static final int WEIGHTED_REP_CAP = 15;

    /** RIR %1RM 对照表（索引 0 = 1次力竭 100%，索引 14 = 15次力竭 63.6%） */
    private static final double[] RIR_PCT = {
            100.0, 95.5, 92.2, 89.2, 86.3, 83.7, 81.1, 78.6, 76.2, 73.9,
            71.7, 69.5, 67.5, 65.5, 63.6
    };

    /**
     * 支持的 1RM 公式枚举（与原版 Settings 中的下拉选项完全对应）
     */
    public static Map<String, String> availableFormulas() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("epley", "经典极限估算公式（默认）");
        map.put("brzycki", "中低次数精准估算公式");
        map.put("weighted", "多公式智能加权融合估算");
        map.put("lombardi", "幂函数力量估算公式");
        map.put("oconner", "保守稳健估算公式");
        map.put("mayhew", "高次数耐力指数公式");
        map.put("wathan", "综合爆发力指数公式");
        map.put("lander", "线性回归估算公式");
        return map;
    }

    /**
     * 计算单组训练的估算 1RM（保留 1 位小数）
     *
     * @param weight  完成重量 (kg)
     * @param reps    完成次数
     * @param formula 公式标识（epley / brzycki / weighted 等）
     * @param rir     保留次数 (Reps in Reserve, 可为 null)
     * @return 估算的 1RM (kg)，若不满足计算条件返回 0.0
     */
    public double estimate1RM(double weight, int reps, String formula, Integer rir) {
        if (!Double.isFinite(weight) || weight <= 0 || reps < 1) {
            return 0.0;
        }
        boolean validRir = rir != null && rir >= 0;

        // 1 次且 RIR=0（或未填 RIR）即真实测得的 1RM
        if (reps == 1 && (!validRir || rir == 0)) {
            return round1(weight);
        }

        String f = formula == null ? "epley" : formula.toLowerCase();
        if ("weighted".equals(f)) {
            double effectiveReps = validRir ? reps + rir : reps;
            if (effectiveReps > WEIGHTED_REP_CAP) {
                return round1(rawFormula("epley", weight, Math.min(reps, REP_CAP)));
            }
            return round1(weightedEstimate(weight, effectiveReps));
        }

        int cappedReps = Math.min(reps, REP_CAP);
        double est = reps == 1 ? weight : rawFormula(f, weight, cappedReps);
        return est > 0 && Double.isFinite(est) ? round1(est) : 0.0;
    }

    /**
     * 七大单一公式原始计算（对应原版 FORMULAS）
     */
    public double rawFormula(String formula, double w, double r) {
        return switch (formula) {
            case "brzycki" -> w * 36.0 / (37.0 - r);
            case "lombardi" -> w * Math.pow(r, 0.1);
            case "oconner" -> w * (1.0 + r / 40.0);
            case "mayhew" -> (w * 100.0) / (52.2 + 41.9 * Math.exp(-0.055 * r));
            case "wathan" -> (w * 100.0) / (48.8 + 53.8 * Math.exp(-0.075 * r));
            case "lander" -> (w * 100.0) / (101.3 - 2.67123 * r);
            default -> w * (1.0 + r / 30.0); // epley
        };
    }

    /**
     * 7 大公式 + RIR 查表动态衰减加权融合估算（对应原版 weightedEstimate）
     */
    public double weightedEstimate(double w, double effectiveReps) {
        double total = 0.0;
        double wsum = 0.0;

        double wEpley = 0.95 * (effectiveReps <= 6 ? 1.0 : Math.max(0.4, 1.0 - (effectiveReps - 6) * 0.12));
        double wBrzycki = 1.10 * (effectiveReps <= 8 ? 1.0 : Math.max(0.3, 1.0 - (effectiveReps - 8) * 0.18));
        double wLombardi = 0.85 * (effectiveReps <= 5 ? 1.0 : Math.max(0.4, 1.0 - (effectiveReps - 5) * 0.10));
        double wOconner = 0.90 * (effectiveReps <= 6 ? 1.0 : Math.max(0.4, 1.0 - (effectiveReps - 6) * 0.12));
        double wMayhew = 0.95 * (effectiveReps <= 8 ? 1.0 : Math.max(0.5, 1.0 - (effectiveReps - 8) * 0.10));
        double wWathan = 0.90 * (effectiveReps <= 7 ? 1.0 : Math.max(0.4, 1.0 - (effectiveReps - 7) * 0.12));
        double wLander = 0.85 * (effectiveReps <= 7 ? 1.0 : Math.max(0.35, 1.0 - (effectiveReps - 7) * 0.15));
        double wRir = 1.00 * (effectiveReps <= 10 ? 1.0 : Math.max(0.4, 1.0 - (effectiveReps - 10) * 0.15));

        total += rawFormula("epley", w, effectiveReps) * wEpley;
        total += rawFormula("brzycki", w, effectiveReps) * wBrzycki;
        total += rawFormula("lombardi", w, effectiveReps) * wLombardi;
        total += rawFormula("oconner", w, effectiveReps) * wOconner;
        total += rawFormula("mayhew", w, effectiveReps) * wMayhew;
        total += rawFormula("wathan", w, effectiveReps) * wWathan;
        total += rawFormula("lander", w, effectiveReps) * wLander;

        int idx = (int) Math.min(Math.max(Math.round(effectiveReps) - 1, 0), RIR_PCT.length - 1);
        double rirEst = (w * 100.0) / RIR_PCT[idx];
        total += rirEst * wRir;

        wsum = wEpley + wBrzycki + wLombardi + wOconner + wMayhew + wWathan + wLander + wRir;
        return total / wsum;
    }

    private static double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }
}
