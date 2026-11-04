package com.opengym.domain;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 渐进超负荷与自动减载（Progressive Overload & Deload）纯函数推导引擎
 *
 * <p>100% 移植自原项目 {@code frontend/src/lib/progression.js}：
 * <ul>
 *   <li>核心架构哲学：不在数据库里死存“下次配重计数器”，每次打开训练台时，以历史打卡记录为唯一事实来源纯函数推导；</li>
 *   <li>支持三大递进策略：LINEAR（线性递增）、DOUBLE（双因素递增：先涨次数再加重量）、GREYSKULL（末组力竭超额翻倍递增）；</li>
 *   <li>支持平台期自动减载（Deload）：连续 3 次训练未完成最低目标次数时，自动建议减载 10%（乘以 0.9 并对齐至 0.5kg）。</li>
 * </ul>
 */
@Component
public class ProgressionEngine {

    /** 默认减载系数：90% */
    public static final double DELOAD_FACTOR = 0.90;

    /**
     * 某次历史训练中某个动作的单组表现摘要
     */
    public record SessionSetSummary(double weightKg, int reps, boolean completed) {}

    /**
     * 推导出的今日训练处方建议
     */
    public record Prescription(
            double recommendedWeightKg,
            int recommendedReps,
            String policyNameZh,
            String reasonBadge,
            String badgeStyle // "up" (绿标进阶) | "hold" (蓝标巩固) | "deload" (橙标减载) | "new" (首次训练)
    ) {}

    /**
     * 纯函数推导下一次训练的推荐配重与次数
     *
     * @param policy         递进策略（LINEAR / DOUBLE / GREYSKULL）
     * @param targetSets     计划目标组数
     * @param repMin         目标次数下限（如 8）
     * @param repMax         目标次数上限（如 12）
     * @param incrementKg    单次递增步长（如杠铃 2.5kg，哑铃 2.0kg）
     * @param recentSessions 按时间倒序排列的最近几次训练组列表（索引 0 为最近一次训练）
     */
    public Prescription prescribeNext(
            String policy,
            int targetSets,
            int repMin,
            int repMax,
            double incrementKg,
            List<List<SessionSetSummary>> recentSessions) {

        String pol = policy == null ? "DOUBLE" : policy.toUpperCase();
        String polZh = switch (pol) {
            case "LINEAR" -> "线性递增";
            case "GREYSKULL" -> "末组冲刺递增";
            default -> "双因素递增";
        };

        double step = incrementKg > 0 ? incrementKg : 2.5;

        if (recentSessions == null || recentSessions.isEmpty() || recentSessions.get(0).isEmpty()) {
            return new Prescription(20.0, repMin, polZh, "首次练习 · 建议从轻重量找发力感", "new");
        }

        List<SessionSetSummary> lastSets = recentSessions.get(0);
        double lastWeight = lastSets.stream()
                .mapToDouble(SessionSetSummary::weightKg)
                .max()
                .orElse(20.0);

        // 1. 检查是否连续 3 次训练未能达到最低目标次数 repMin -> 触发 90% 自动减载 (Deload)
        if (recentSessions.size() >= 3) {
            boolean threeMisses = recentSessions.subList(0, 3).stream().allMatch(sets ->
                    sets.size() < targetSets || sets.stream().anyMatch(s -> !s.completed() || s.reps() < repMin)
            );
            if (threeMisses && lastWeight > 0) {
                double deloadWeight = roundToHalfKg(lastWeight * DELOAD_FACTOR);
                return new Prescription(
                        deloadWeight,
                        repMin,
                        polZh,
                        String.format("⚡ 自动减载 10%%（由 %.1fkg 降至 %.1fkg，消除累积神经疲劳）", lastWeight, deloadWeight),
                        "deload"
                );
            }
        }

        // 2. GREYSKULL 策略：看最后一组（AMRAP 竭力组）是否超过目标上限
        if ("GREYSKULL".equals(pol)) {
            SessionSetSummary amrapSet = lastSets.get(lastSets.size() - 1);
            if (amrapSet.completed() && amrapSet.reps() >= repMax + 2) {
                double nextW = roundToHalfKg(lastWeight + step * 2);
                return new Prescription(nextW, repMin, polZh,
                        String.format("🔥 末组超额完成 %d 次！今日翻倍进阶 +%.1f kg", amrapSet.reps(), step * 2), "up");
            } else if (amrapSet.completed() && amrapSet.reps() >= repMax) {
                double nextW = roundToHalfKg(lastWeight + step);
                return new Prescription(nextW, repMin, polZh,
                        String.format("↑ 末组达标（%d次），今日进阶 +%.1f kg", amrapSet.reps(), step), "up");
            }
        }

        // 3. LINEAR（线性递增）：只要上次每一组都达到了最低目标次数 repMin 即加重
        if ("LINEAR".equals(pol)) {
            boolean allHitMin = lastSets.size() >= targetSets &&
                    lastSets.stream().allMatch(s -> s.completed() && s.reps() >= repMin);
            if (allHitMin) {
                double nextW = roundToHalfKg(lastWeight + step);
                return new Prescription(nextW, repMin, polZh,
                        String.format("↑ 上次 %d 组全部达标，今日线性加重 +%.1f kg", targetSets, step), "up");
            }
        }

        // 4. DOUBLE（双因素递增）：所有组都达到次数上限 repMax 才加重量并回到 repMin；否则保持重量、目标次数 +1
        boolean allHitMax = lastSets.size() >= targetSets &&
                lastSets.stream().allMatch(s -> s.completed() && s.reps() >= repMax);
        if (allHitMax) {
            double nextW = roundToHalfKg(lastWeight + step);
            return new Prescription(nextW, repMin, polZh,
                    String.format("🏆 上次 %d×%d 满格通关！今日进阶 +%.1f kg（重置为 %d 次）", targetSets, repMax, step, repMin), "up");
        }

        int minDoneReps = lastSets.stream().mapToInt(SessionSetSummary::reps).min().orElse(repMin);
        int nextTargetReps = Math.min(repMax, Math.max(repMin, minDoneReps + 1));
        return new Prescription(
                lastWeight,
                nextTargetReps,
                polZh,
                String.format("保持 %.1f kg · 今日目标冲击每组 %d 次（满 %d 次后自动加重）", lastWeight, nextTargetReps, repMax),
                "hold"
        );
    }

    private static double roundToHalfKg(double w) {
        return Math.round(w * 2.0) / 2.0;
    }
}
