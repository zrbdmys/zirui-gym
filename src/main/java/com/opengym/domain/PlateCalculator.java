package com.opengym.domain;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 杠铃片单侧最优挂片计算器
 *
 * <p>移植自原项目 {@code frontend/src/lib/bar.js}：
 * 根据目标总重量与空杆重量（默认 20kg 奥杆），按 IPF 国际力量举标准颜色编码分解每侧需挂的杠铃片。
 */
@Component
public class PlateCalculator {

    private static final double[] STANDARD_PLATES_KG = {25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25};

    public record PlateChip(
            double weightKg,
            String label,
            String colorHex,
            int heightPx
    ) {}

    public record PlatePlan(
            double targetWeightKg,
            double barWeightKg,
            double achievedWeightKg,
            List<PlateChip> perSidePlates,
            String summaryText
    ) {}

    /**
     * 计算单侧挂片方案
     */
    public PlatePlan calculate(double targetWeightKg, double barWeightKg) {
        double bar = barWeightKg > 0 ? barWeightKg : 20.0;
        if (targetWeightKg <= bar) {
            return new PlatePlan(targetWeightKg, bar, bar, List.of(), "仅需标准空杆 (" + fmt(bar) + " kg)，无需挂片");
        }

        double remPerSide = (targetWeightKg - bar) / 2.0;
        List<PlateChip> chips = new ArrayList<>();

        for (double p : STANDARD_PLATES_KG) {
            while (remPerSide + 1e-6 >= p) {
                chips.add(new PlateChip(p, fmt(p), colorFor(p), heightFor(p)));
                remPerSide -= p;
            }
        }

        double perSideSum = chips.stream().mapToDouble(PlateChip::weightKg).sum();
        double achieved = bar + perSideSum * 2.0;

        if (chips.isEmpty()) {
            return new PlatePlan(targetWeightKg, bar, bar, List.of(), "仅空杆 (" + fmt(bar) + " kg)");
        }

        String joined = String.join(" + ", chips.stream().map(c -> c.label() + "kg").toList());
        String summary = String.format("空杆 %skg ｜ 单侧挂片：%s", fmt(bar), joined);
        return new PlatePlan(targetWeightKg, bar, achieved, chips, summary);
    }

    private static String colorFor(double p) {
        if (p >= 25.0) return "#ff3b30"; // 25kg 国际标准红片
        if (p >= 20.0) return "#007aff"; // 20kg 国际标准蓝片
        if (p >= 15.0) return "#ffcc00"; // 15kg 国际标准黄片
        if (p >= 10.0) return "#34c759"; // 10kg 国际标准绿片
        if (p >= 5.0) return "#5856d6";  // 5kg 紫蓝片
        if (p >= 2.5) return "#ff9500";  // 2.5kg 橙片
        return "#8e8e93";                // 1.25kg 小灰片
    }

    private static int heightFor(double p) {
        if (p >= 20.0) return 44;
        if (p >= 15.0) return 38;
        if (p >= 10.0) return 34;
        if (p >= 5.0) return 28;
        return 24;
    }

    private static String fmt(double v) {
        return v == (long) v ? String.format("%d", (long) v) : String.format("%s", v);
    }
}
