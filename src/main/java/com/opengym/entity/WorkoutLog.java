package com.opengym.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 训练打卡主记录实体（代表一次完整的训练课）
 */
@Entity
@Table(name = "workout_logs")
public class WorkoutLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 64)
    private String routineName;

    @Column(nullable = false)
    private Instant startedAt = Instant.now();

    @Column(nullable = false)
    private int durationMinutes = 45;

    private Double bodyWeightKg;

    @Column(length = 255)
    private String note;

    @Column(nullable = false)
    private double totalVolumeKg = 0.0;

    @Column(nullable = false)
    private int totalSets = 0;

    @OneToMany(mappedBy = "workoutLog", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    private List<WorkoutSetLog> sets = new ArrayList<>();

    public WorkoutLog() {}

    public WorkoutLog(Long userId, String routineName, Instant startedAt, int durationMinutes, Double bodyWeightKg, String note) {
        this.userId = userId;
        this.routineName = routineName;
        this.startedAt = startedAt;
        this.durationMinutes = durationMinutes;
        this.bodyWeightKg = bodyWeightKg;
        this.note = note;
    }

    public void addSet(WorkoutSetLog setLog) {
        setLog.setWorkoutLog(this);
        this.sets.add(setLog);
        recalculateTotals();
    }

    public void recalculateTotals() {
        double vol = 0.0;
        int cnt = 0;
        for (WorkoutSetLog s : sets) {
            if (s.isCompleted()) {
                cnt++;
                if (!"WARMUP".equalsIgnoreCase(s.getSetType())) {
                    vol += s.getWeightKg() * s.getReps();
                }
            }
        }
        this.totalVolumeKg = Math.round(vol * 10.0) / 10.0;
        this.totalSets = cnt;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getRoutineName() { return routineName; }
    public void setRoutineName(String routineName) { this.routineName = routineName; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public int getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
    public Double getBodyWeightKg() { return bodyWeightKg; }
    public void setBodyWeightKg(Double bodyWeightKg) { this.bodyWeightKg = bodyWeightKg; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public double getTotalVolumeKg() { return totalVolumeKg; }
    public int getTotalSets() { return totalSets; }
    public List<WorkoutSetLog> getSets() { return sets; }
}
