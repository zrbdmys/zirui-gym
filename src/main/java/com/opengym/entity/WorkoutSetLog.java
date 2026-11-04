package com.opengym.entity;

import jakarta.persistence.*;

/**
 * 训练打卡单组数据明细实体
 */
@Entity
@Table(name = "workout_set_logs")
public class WorkoutSetLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workout_id", nullable = false)
    private WorkoutLog workoutLog;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "exercise_id", nullable = false)
    private Exercise exercise;

    @Column(nullable = false)
    private int setNumber = 1;

    /** WARMUP (热身组) / NORMAL (正式组) / TOP (极限冲击组) */
    @Column(nullable = false, length = 16)
    private String setType = "NORMAL";

    @Column(nullable = false)
    private double weightKg = 0.0;

    @Column(nullable = false)
    private int reps = 0;

    /** 保留次数 Reps in Reserve (0=力竭, 1=保留1次, 2=保留2次) */
    private Integer rir = 1;

    /** 当组估算的等效 1RM (kg) */
    @Column(nullable = false)
    private double estimated1Rm = 0.0;

    /** 是否打破历史 1RM 个人纪录 */
    @Column(nullable = false)
    private boolean prRecord = false;

    @Column(nullable = false)
    private boolean completed = true;

    public WorkoutSetLog() {}

    public WorkoutSetLog(Exercise exercise, int setNumber, String setType, double weightKg, int reps, Integer rir, double estimated1Rm, boolean prRecord) {
        this.exercise = exercise;
        this.setNumber = setNumber;
        this.setType = setType;
        this.weightKg = weightKg;
        this.reps = reps;
        this.rir = rir;
        this.estimated1Rm = estimated1Rm;
        this.prRecord = prRecord;
        this.completed = true;
    }

    public Long getId() { return id; }
    public WorkoutLog getWorkoutLog() { return workoutLog; }
    public void setWorkoutLog(WorkoutLog workoutLog) { this.workoutLog = workoutLog; }
    public Exercise getExercise() { return exercise; }
    public void setExercise(Exercise exercise) { this.exercise = exercise; }
    public int getSetNumber() { return setNumber; }
    public void setSetNumber(int setNumber) { this.setNumber = setNumber; }
    public String getSetType() { return setType; }
    public void setSetType(String setType) { this.setType = setType; }
    public double getWeightKg() { return weightKg; }
    public void setWeightKg(double weightKg) { this.weightKg = weightKg; }
    public int getReps() { return reps; }
    public void setReps(int reps) { this.reps = reps; }
    public Integer getRir() { return rir; }
    public void setRir(Integer rir) { this.rir = rir; }
    public double getEstimated1Rm() { return estimated1Rm; }
    public void setEstimated1Rm(double estimated1Rm) { this.estimated1Rm = estimated1Rm; }
    public boolean isPrRecord() { return prRecord; }
    public void setPrRecord(boolean prRecord) { this.prRecord = prRecord; }
    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }
}
