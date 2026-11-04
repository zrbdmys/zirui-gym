package com.opengym.entity;

import jakarta.persistence.*;

/**
 * 健身动作图谱实体（关联原版静图 still/*.webp 与连贯动图 clip/*.mp4）
 */
@Entity
@Table(name = "exercises")
public class Exercise {

    @Id
    @Column(length = 16)
    private String id;

    @Column(nullable = false, length = 16)
    private String femaleId;

    @Column(nullable = false, length = 128)
    private String nameZh;

    @Column(nullable = false, length = 128)
    private String nameEn;

    @Column(nullable = false, length = 32)
    private String primaryMuscle;

    @Column(nullable = false, length = 32)
    private String primaryMuscleZh;

    @Column(length = 128)
    private String secondaryMuscles;

    @Column(length = 128)
    private String secondaryMusclesZh;

    @Column(nullable = false, length = 32)
    private String equipment;

    @Column(nullable = false, length = 32)
    private String equipmentZh;

    @Column(nullable = false, length = 32)
    private String category = "strength";

    @Column(nullable = false, length = 512)
    private String descriptionZh;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String instructionsText; // 使用 "||" 分隔每一步中文指南

    public Exercise() {}

    /**
     * 根据用户设置的性别（male/female）返回对应的缩略静图路径
     */
    public String stillUrl(String figure) {
        String code = ("female".equalsIgnoreCase(figure) && femaleId != null && !femaleId.isBlank()) ? femaleId : id;
        return "/exercise-media/still/" + code + ".webp";
    }

    /**
     * 根据用户设置的性别（male/female）返回对应的连贯动作演示动图路径 (.mp4)
     */
    public String clipUrl(String figure) {
        String code = ("female".equalsIgnoreCase(figure) && femaleId != null && !femaleId.isBlank()) ? femaleId : id;
        return "/exercise-media/clip/" + code + ".mp4";
    }

    public String[] getInstructionSteps() {
        if (instructionsText == null || instructionsText.isBlank()) {
            return new String[0];
        }
        return instructionsText.split("\\|\\|");
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getFemaleId() { return femaleId; }
    public void setFemaleId(String femaleId) { this.femaleId = femaleId; }
    public String getNameZh() { return nameZh; }
    public void setNameZh(String nameZh) { this.nameZh = nameZh; }
    public String getNameEn() { return nameEn; }
    public void setNameEn(String nameEn) { this.nameEn = nameEn; }
    public String getPrimaryMuscle() { return primaryMuscle; }
    public void setPrimaryMuscle(String primaryMuscle) { this.primaryMuscle = primaryMuscle; }
    public String getPrimaryMuscleZh() { return primaryMuscleZh; }
    public void setPrimaryMuscleZh(String primaryMuscleZh) { this.primaryMuscleZh = primaryMuscleZh; }
    public String getSecondaryMuscles() { return secondaryMuscles; }
    public void setSecondaryMuscles(String secondaryMuscles) { this.secondaryMuscles = secondaryMuscles; }
    public String getSecondaryMusclesZh() { return secondaryMusclesZh; }
    public void setSecondaryMusclesZh(String secondaryMusclesZh) { this.secondaryMusclesZh = secondaryMusclesZh; }
    public String getEquipment() { return equipment; }
    public void setEquipment(String equipment) { this.equipment = equipment; }
    public String getEquipmentZh() { return equipmentZh; }
    public void setEquipmentZh(String equipmentZh) { this.equipmentZh = equipmentZh; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getDescriptionZh() { return descriptionZh; }
    public void setDescriptionZh(String descriptionZh) { this.descriptionZh = descriptionZh; }
    public String getInstructionsText() { return instructionsText; }
    public void setInstructionsText(String instructionsText) { this.instructionsText = instructionsText; }
}
