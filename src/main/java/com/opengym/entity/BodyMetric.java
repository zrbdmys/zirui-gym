package com.opengym.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

/**
 * 身体体重与体脂率记录实体
 */
@Entity
@Table(name = "body_metrics")
public class BodyMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private LocalDate recordedDate;

    @Column(nullable = false)
    private double weightKg;

    private Double bodyFatPct;

    @Column(length = 128)
    private String note;

    public BodyMetric() {}

    public BodyMetric(Long userId, LocalDate recordedDate, double weightKg, Double bodyFatPct, String note) {
        this.userId = userId;
        this.recordedDate = recordedDate;
        this.weightKg = weightKg;
        this.bodyFatPct = bodyFatPct;
        this.note = note;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public LocalDate getRecordedDate() { return recordedDate; }
    public void setRecordedDate(LocalDate recordedDate) { this.recordedDate = recordedDate; }
    public double getWeightKg() { return weightKg; }
    public void setWeightKg(double weightKg) { this.weightKg = weightKg; }
    public Double getBodyFatPct() { return bodyFatPct; }
    public void setBodyFatPct(Double bodyFatPct) { this.bodyFatPct = bodyFatPct; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}
