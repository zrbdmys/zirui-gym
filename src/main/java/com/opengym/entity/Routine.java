package com.opengym.entity;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 训练计划模板实体（Routine，如：A. 推类日 / B. 拉类日 / C. 下肢日）
 */
@Entity
@Table(name = "routines")
public class Routine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false, length = 32)
    private String dayLabel;

    /** 渐进超负荷策略：DOUBLE (双因素递增) / LINEAR (线性递增) / GREYSKULL (末组力竭递增) */
    @Column(nullable = false, length = 24)
    private String progressionPolicy = "DOUBLE";

    @Column(nullable = false)
    private int sortOrder = 0;

    /** AI 智能计划生成的专属训练叮嘱与伤痛防护建议 */
    @Column(length = 512)
    private String coachNote;

    @OneToMany(mappedBy = "routine", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("sortOrder ASC")
    private List<RoutineItem> items = new ArrayList<>();

    public Routine() {}

    public Routine(Long userId, String name, String dayLabel, String progressionPolicy, int sortOrder) {
        this.userId = userId;
        this.name = name;
        this.dayLabel = dayLabel;
        this.progressionPolicy = progressionPolicy;
        this.sortOrder = sortOrder;
    }

    public void addItem(RoutineItem item) {
        item.setRoutine(this);
        this.items.add(item);
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDayLabel() { return dayLabel; }
    public void setDayLabel(String dayLabel) { this.dayLabel = dayLabel; }
    public String getProgressionPolicy() { return progressionPolicy; }
    public void setProgressionPolicy(String progressionPolicy) { this.progressionPolicy = progressionPolicy; }
    public String getProgressionPolicyZh() {
        if ("LINEAR".equalsIgnoreCase(progressionPolicy)) return "线性递增";
        if ("GREYSKULL".equalsIgnoreCase(progressionPolicy)) return "末组冲刺递增";
        return "双因素递增";
    }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public String getCoachNote() { return coachNote; }
    public void setCoachNote(String coachNote) { this.coachNote = coachNote; }
    public List<RoutineItem> getItems() { return items; }
}
