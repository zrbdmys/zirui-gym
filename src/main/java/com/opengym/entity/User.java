package com.opengym.entity;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * 用户与个性化外观/算法偏好实体
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String username;

    @Column(nullable = false, length = 64)
    private String displayName;

    @Column(nullable = false, length = 128)
    private String passwordHash;

    /** 默认清爽浅色模式 light，可选 light / dark */
    @Column(nullable = false, length = 16)
    private String theme = "light";

    /** 主题强调色：sky / lime / orange / violet / pink / red / teal / gold 或 #rrggbb */
    @Column(nullable = false, length = 32)
    private String accent = "sky";

    /** 人体解剖图与动作动图性别：male / female */
    @Column(nullable = false, length = 16)
    private String bodyFigure = "male";

    /** 重量单位：kg / lb */
    @Column(nullable = false, length = 8)
    private String weightUnit = "kg";

    /** 1RM 计算公式：epley / brzycki / weighted / lombardi / oconner / mayhew / wathan / lander */
    @Column(nullable = false, length = 24)
    private String oneRmFormula = "epley";

    /** 杠铃标准空杆重量 (kg) */
    @Column(nullable = false)
    private double barWeightKg = 20.0;

    /** AI 引擎模式：local (内置运动科学引擎) / cloud (云端大模型密钥接入) */
    @Column(length = 32)
    private String aiProvider = "local";

    /** 云端大模型 API 地址（选填，留空则根据密钥与模型自动识别） */
    @Column(length = 256)
    private String aiBaseUrl = "";

    /** 云端大模型 API Key（留空则自动使用内置运动科学专家引擎） */
    @Column(length = 256)
    private String aiApiKey = "";

    /** 云端大模型名称（由用户根据自己的密钥自由填写） */
    @Column(length = 64)
    private String aiModel = "";

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public User() {}

    public User(String username, String displayName, String passwordHash) {
        this.username = username;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.theme = "light";
        this.accent = "sky";
        this.bodyFigure = "male";
        this.weightUnit = "kg";
        this.oneRmFormula = "epley";
        this.barWeightKg = 20.0;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getTheme() { return theme; }
    public void setTheme(String theme) { this.theme = theme; }
    public String getAccent() { return accent; }
    public void setAccent(String accent) { this.accent = accent; }
    public String getBodyFigure() { return bodyFigure; }
    public void setBodyFigure(String bodyFigure) { this.bodyFigure = bodyFigure; }
    public String getWeightUnit() { return weightUnit; }
    public void setWeightUnit(String weightUnit) { this.weightUnit = weightUnit; }
    public String getOneRmFormula() { return oneRmFormula; }
    public void setOneRmFormula(String oneRmFormula) { this.oneRmFormula = oneRmFormula; }
    public double getBarWeightKg() { return barWeightKg; }
    public void setBarWeightKg(double barWeightKg) { this.barWeightKg = barWeightKg; }
    public String getAiProvider() { return aiProvider == null ? "local" : aiProvider; }
    public void setAiProvider(String aiProvider) { this.aiProvider = aiProvider; }
    public String getAiBaseUrl() {
        if (aiBaseUrl == null) return "";
        if ((aiApiKey == null || aiApiKey.isBlank()) && "https://api.deepseek.com/v1/chat/completions".equals(aiBaseUrl)) {
            return "";
        }
        return aiBaseUrl;
    }
    public void setAiBaseUrl(String aiBaseUrl) { this.aiBaseUrl = aiBaseUrl; }
    public String getAiApiKey() { return aiApiKey == null ? "" : aiApiKey; }
    public void setAiApiKey(String aiApiKey) { this.aiApiKey = aiApiKey; }
    public String getAiModel() {
        if (aiModel == null) return "";
        if ((aiApiKey == null || aiApiKey.isBlank()) && "deepseek-chat".equals(aiModel)) {
            return "";
        }
        return aiModel;
    }
    public void setAiModel(String aiModel) { this.aiModel = aiModel; }
    public Instant getCreatedAt() { return createdAt; }
}
