-- ============================================================================
-- openGym 纯 Java 全栈版 - 标准关系型数据库建表脚本 (兼容 MySQL 8.0+ / H2)
-- ============================================================================
-- 说明：
-- 1. 本系统默认使用嵌入式 H2 文件数据库（位于 ./data/opengym.mv.db），无需安装任何数据库即可直接启动。
-- 2. 若需切换至本地 MySQL，只需在数据库中执行本脚本，并在 application.yml 中开启 MySQL 数据源配置。
-- ============================================================================

CREATE DATABASE IF NOT EXISTS opengym DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE opengym;

-- 1. 用户与个性化偏好设置表
CREATE TABLE IF NOT EXISTS users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    username VARCHAR(64) NOT NULL UNIQUE COMMENT '登录用户名',
    display_name VARCHAR(64) NOT NULL COMMENT '界面显示昵称',
    password_hash VARCHAR(128) NOT NULL COMMENT 'BCrypt 加密密码哈希',
    theme VARCHAR(16) NOT NULL DEFAULT 'light' COMMENT '界面主题：light(浅色) / dark(深色) / system(跟随系统)',
    accent VARCHAR(32) NOT NULL DEFAULT 'sky' COMMENT '主题强调色：sky/lime/orange/violet/pink/red/teal/gold 或 #rrggbb',
    body_figure VARCHAR(16) NOT NULL DEFAULT 'male' COMMENT '人体肌肉图与动作图性别：male(男) / female(女)',
    weight_unit VARCHAR(8) NOT NULL DEFAULT 'kg' COMMENT '重量单位：kg / lb',
    one_rm_formula VARCHAR(24) NOT NULL DEFAULT 'epley' COMMENT '1RM计算公式：epley/brzycki/lombardi/oconner/mayhew/wathan/lander/weighted',
    bar_weight_kg DOUBLE NOT NULL DEFAULT 20.0 COMMENT '标准杠铃空杆重量(kg)',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '注册时间'
) COMMENT='用户与个性化设置表';

-- 2. 动作图谱字典表（含原版静图/动图映射与中文4步指南）
CREATE TABLE IF NOT EXISTS exercises (
    id VARCHAR(16) PRIMARY KEY COMMENT '原版动作编号（如 0025 代表杠铃平板卧推）',
    female_id VARCHAR(16) NOT NULL COMMENT '女性演示图对应的编号（如 2440）',
    name_zh VARCHAR(128) NOT NULL COMMENT '中文标准名称',
    name_en VARCHAR(128) NOT NULL COMMENT '英文原名',
    primary_muscle VARCHAR(32) NOT NULL COMMENT '主发力肌群英文标识（用于SVG人体图着色）',
    primary_muscle_zh VARCHAR(32) NOT NULL COMMENT '主发力肌群中文名称',
    secondary_muscles VARCHAR(128) COMMENT '协同发力肌群英文标识列表（逗号分隔）',
    secondary_muscles_zh VARCHAR(128) COMMENT '协同发力肌群中文名称',
    equipment VARCHAR(32) NOT NULL COMMENT '器械类型英文标识',
    equipment_zh VARCHAR(32) NOT NULL COMMENT '器械类型中文名称',
    category VARCHAR(32) NOT NULL DEFAULT 'strength' COMMENT '动作类别',
    description_zh VARCHAR(512) NOT NULL COMMENT '中文动作解剖与发力概述',
    instructions_json TEXT NOT NULL COMMENT '4步中文动作执行指南(JSON数组)'
) COMMENT='健身动作图谱库';

-- 3. 训练计划模板表（Routine，如：推日 / 拉日 / 腿日）
CREATE TABLE IF NOT EXISTS routines (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '计划ID',
    user_id BIGINT NOT NULL COMMENT '所属用户ID',
    name VARCHAR(64) NOT NULL COMMENT '计划名称（如：A. 推类日 · 胸肩三头强化）',
    day_label VARCHAR(32) NOT NULL COMMENT '排期标签（如：周一 / 周四 或 循环第1天）',
    progression_policy VARCHAR(24) NOT NULL DEFAULT 'DOUBLE' COMMENT '默认渐进超负荷策略：LINEAR(线性递增) / DOUBLE(双因素递增) / GREYSKULL',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '排序序号',
    CONSTRAINT fk_routine_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) COMMENT='训练计划表';

-- 4. 训练计划动作明细表
CREATE TABLE IF NOT EXISTS routine_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '明细ID',
    routine_id BIGINT NOT NULL COMMENT '所属计划ID',
    exercise_id VARCHAR(16) NOT NULL COMMENT '关联动作ID',
    target_sets INT NOT NULL DEFAULT 3 COMMENT '目标组数',
    rep_min INT NOT NULL DEFAULT 8 COMMENT '目标次数下限',
    rep_max INT NOT NULL DEFAULT 12 COMMENT '目标次数上限',
    increment_kg DOUBLE NOT NULL DEFAULT 2.5 COMMENT '达标后递增重量步长(kg)',
    rest_seconds INT NOT NULL DEFAULT 90 COMMENT '组间休息秒数',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '动作顺序',
    CONSTRAINT fk_item_routine FOREIGN KEY (routine_id) REFERENCES routines(id) ON DELETE CASCADE,
    CONSTRAINT fk_item_exercise FOREIGN KEY (exercise_id) REFERENCES exercises(id)
) COMMENT='训练计划动作编排明细表';

-- 5. 训练打卡主记录表（WorkoutLog）
CREATE TABLE IF NOT EXISTS workout_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '训练记录ID',
    user_id BIGINT NOT NULL COMMENT '所属用户ID',
    routine_name VARCHAR(64) NOT NULL COMMENT '当次训练主题名称',
    started_at TIMESTAMP NOT NULL COMMENT '训练开始时间',
    duration_minutes INT NOT NULL DEFAULT 45 COMMENT '训练耗时(分钟)',
    body_weight_kg DOUBLE COMMENT '训练当日测量体重(kg)',
    note VARCHAR(255) COMMENT '训练体感备注',
    total_volume_kg DOUBLE NOT NULL DEFAULT 0.0 COMMENT '当次训练总容量(kg = Σ重量×次数)',
    total_sets INT NOT NULL DEFAULT 0 COMMENT '当次完成总组数',
    CONSTRAINT fk_workout_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) COMMENT='训练打卡历史主表';

-- 6. 训练打卡每组明细表（WorkoutSetLog）
CREATE TABLE IF NOT EXISTS workout_set_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '组次ID',
    workout_id BIGINT NOT NULL COMMENT '所属训练记录ID',
    exercise_id VARCHAR(16) NOT NULL COMMENT '动作ID',
    set_number INT NOT NULL COMMENT '第几组(1, 2, 3...)',
    set_type VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT '组类型：WARMUP(热身组) / NORMAL(正式组) / TOP(极限组)',
    weight_kg DOUBLE NOT NULL COMMENT '完成重量(kg)',
    reps INT NOT NULL COMMENT '完成次数',
    rir INT DEFAULT 1 COMMENT '保留次数 RIR (Reps In Reserve, 0表示力竭)',
    estimated_1rm DOUBLE NOT NULL DEFAULT 0.0 COMMENT '由 OneRmEngine 实时计算的当组等效 1RM (kg)',
    pr_record BOOLEAN NOT NULL DEFAULT FALSE COMMENT '是否打破历史 1RM 个人纪录(PR)',
    completed BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否已完成打勾',
    CONSTRAINT fk_set_workout FOREIGN KEY (workout_id) REFERENCES workout_logs(id) ON DELETE CASCADE,
    CONSTRAINT fk_set_exercise FOREIGN KEY (exercise_id) REFERENCES exercises(id)
) COMMENT='训练打卡每组数据明细表';

-- 7. 身体体重与体征历史表
CREATE TABLE IF NOT EXISTS body_metrics (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '记录ID',
    user_id BIGINT NOT NULL COMMENT '所属用户ID',
    recorded_date DATE NOT NULL COMMENT '测量日期',
    weight_kg DOUBLE NOT NULL COMMENT '体重(kg)',
    body_fat_pct DOUBLE COMMENT '体脂率(%)',
    note VARCHAR(128) COMMENT '备注（如：晨起空腹）',
    CONSTRAINT fk_metric_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) COMMENT='体重与体脂历史记录表';
