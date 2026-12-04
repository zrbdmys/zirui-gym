package com.opengym.entity;

import jakarta.persistence.*;

/**
 * 训练计划中的单个动作配置项
 */
@Entity
@Table(name = "routine_items")
public class RoutineItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "routine_id", nullable = false)
    private Routine routine;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "exercise_id", nullable = false)
    private Exercise exercise;

    @Column(nullable = false)
    private int targetSets = 3;

    @Column
    private Double targetWeightKg = 20.0;

    @Column(nullable = false)
    private int repMin = 10;

    @Column(nullable = false)
    private int repMax = 10;

    @Column(nullable = false)
    private double incrementKg = 2.5;

    @Column(nullable = false)
    private int restSeconds = 90;

    @Column(nullable = false)
    private int sortOrder = 0;

    /** 动作在计划中的角色：WARMUP（热身激活） / MAIN（正式训练） */
    @Column(length = 16)
    private String itemRole = "MAIN";

    public RoutineItem() {}

    public RoutineItem(Exercise exercise, int targetSets, int repMin, int repMax, double incrementKg, int restSeconds, int sortOrder) {
        this(exercise, 20.0, targetSets, repMin, repMax, incrementKg, restSeconds, sortOrder, "MAIN");
    }

    public RoutineItem(Exercise exercise, int targetSets, int repMin, int repMax, double incrementKg, int restSeconds, int sortOrder, String itemRole) {
        this(exercise, "WARMUP".equalsIgnoreCase(itemRole) ? 0.0 : 20.0, targetSets, repMin, repMax, incrementKg, restSeconds, sortOrder, itemRole);
    }

    public RoutineItem(Exercise exercise, double targetWeightKg, int targetSets, int repMin, int repMax, double incrementKg, int restSeconds, int sortOrder, String itemRole) {
        this.exercise = exercise;
        this.targetWeightKg = targetWeightKg;
        this.targetSets = targetSets;
        this.repMin = repMin;
        this.repMax = repMax;
        this.incrementKg = incrementKg;
        this.restSeconds = restSeconds;
        this.sortOrder = sortOrder;
        this.itemRole = (itemRole == null || itemRole.isBlank()) ? "MAIN" : itemRole;
    }

    public Long getId() { return id; }
    public Routine getRoutine() { return routine; }
    public void setRoutine(Routine routine) { this.routine = routine; }
    public Exercise getExercise() { return exercise; }
    public void setExercise(Exercise exercise) { this.exercise = exercise; }
    public double getTargetWeightKg() { return targetWeightKg != null ? targetWeightKg : 20.0; }
    public void setTargetWeightKg(Double targetWeightKg) { this.targetWeightKg = targetWeightKg != null ? targetWeightKg : 20.0; }
    public int getTargetSets() { return targetSets; }
    public void setTargetSets(int targetSets) { this.targetSets = targetSets; }
    public int getTargetReps() { return repMax > 0 ? repMax : repMin; }
    public int getRepMin() { return repMin; }
    public void setRepMin(int repMin) { this.repMin = repMin; }
    public int getRepMax() { return repMax; }
    public void setRepMax(int repMax) { this.repMax = repMax; }
    public double getIncrementKg() { return incrementKg; }
    public void setIncrementKg(double incrementKg) { this.incrementKg = incrementKg; }
    public int getRestSeconds() { return restSeconds; }
    public void setRestSeconds(int restSeconds) { this.restSeconds = restSeconds; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public String getItemRole() { return itemRole == null ? "MAIN" : itemRole; }
    public void setItemRole(String itemRole) { this.itemRole = itemRole; }
    public boolean isWarmupItem() { return "WARMUP".equalsIgnoreCase(itemRole); }
}
