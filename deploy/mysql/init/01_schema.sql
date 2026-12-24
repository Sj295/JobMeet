-- ============================================================
-- 职遇 JobMeet — 微服务分库初始化 DDL
-- 共 9 个业务库，按领域边界隔离
-- ============================================================

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS recruit_user DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_company DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_job DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_resume DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_application DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_interview DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_jobfair DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_notification DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS recruit_analytics DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 1. 用户服务库 recruit_user
USE recruit_user;
CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    real_name VARCHAR(64) NOT NULL,
    email VARCHAR(128) DEFAULT NULL,
    phone VARCHAR(32) DEFAULT NULL,
    role VARCHAR(32) NOT NULL COMMENT 'CANDIDATE / RECRUITER / ADMIN',
    company_id BIGINT DEFAULT NULL,
    avatar_url VARCHAR(512) DEFAULT NULL,
    status TINYINT NOT NULL DEFAULT 1 COMMENT '1正常 0禁用',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_role (role),
    INDEX idx_company (company_id)
) ENGINE=InnoDB;

-- 2. 企业服务库 recruit_company
USE recruit_company;
CREATE TABLE IF NOT EXISTS company (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    short_name VARCHAR(64) DEFAULT NULL,
    industry VARCHAR(64) NOT NULL,
    scale VARCHAR(32) NOT NULL COMMENT '100-499人 / 1000-9999人 等',
    city VARCHAR(64) NOT NULL,
    address VARCHAR(255) DEFAULT NULL,
    website VARCHAR(255) DEFAULT NULL,
    logo_url VARCHAR(512) DEFAULT NULL,
    license_no VARCHAR(64) NOT NULL,
    license_doc_url VARCHAR(512) DEFAULT NULL,
    description TEXT,
    owner_user_id BIGINT NOT NULL,
    audit_status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED',
    audit_remark VARCHAR(255) DEFAULT NULL,
    risk_level VARCHAR(16) NOT NULL DEFAULT 'LOW' COMMENT 'LOW / MEDIUM / HIGH',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_audit_status (audit_status),
    INDEX idx_owner (owner_user_id)
) ENGINE=InnoDB;

-- 3. 职位服务库 recruit_job
USE recruit_job;
CREATE TABLE IF NOT EXISTS job_posting (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    company_name VARCHAR(128) NOT NULL,
    recruiter_id BIGINT NOT NULL,
    title VARCHAR(128) NOT NULL,
    category VARCHAR(64) NOT NULL,
    city VARCHAR(64) NOT NULL,
    salary_min INT NOT NULL COMMENT '月薪下限(K)',
    salary_max INT NOT NULL COMMENT '月薪上限(K)',
    experience_years VARCHAR(32) NOT NULL COMMENT '1-3年 / 3-5年 / 5年以上',
    education VARCHAR(32) NOT NULL DEFAULT '本科',
    skills_json JSON COMMENT '核心技能标签列表',
    description TEXT NOT NULL,
    requirements TEXT NOT NULL,
    ai_persona_json JSON COMMENT 'AI生成的岗位能力画像权重',
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT 'DRAFT / PENDING_AUDIT / OPEN / CLOSED / REJECTED',
    audit_remark VARCHAR(255) DEFAULT NULL,
    headcount INT NOT NULL DEFAULT 1,
    view_count INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_company (company_id),
    INDEX idx_city_status (city, status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS intent_dictionary (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dict_type VARCHAR(32) NOT NULL COMMENT 'SKILL / CITY / ROLE / BENEFIT',
    canonical_term VARCHAR(64) NOT NULL,
    synonyms_json JSON NOT NULL COMMENT '同义词数组',
    weight DOUBLE NOT NULL DEFAULT 1.0,
    enabled TINYINT NOT NULL DEFAULT 1,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_type_term (dict_type, canonical_term)
) ENGINE=InnoDB;

-- 4. 简历服务库 recruit_resume
USE recruit_resume;
CREATE TABLE IF NOT EXISTS candidate_resume (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    full_name VARCHAR(64) NOT NULL,
    target_role VARCHAR(128) NOT NULL,
    city VARCHAR(64) NOT NULL,
    experience_years INT NOT NULL DEFAULT 0,
    education VARCHAR(64) NOT NULL,
    expected_salary_min INT DEFAULT 15,
    expected_salary_max INT DEFAULT 25,
    skills_json JSON,
    summary TEXT,
    experiences_json JSON COMMENT '工作/项目经历列表',
    raw_text LONGTEXT,
    file_url VARCHAR(512) DEFAULT NULL,
    mongo_doc_id VARCHAR(64) DEFAULT NULL,
    ai_diagnosis_score INT DEFAULT NULL,
    ai_diagnosis_json JSON COMMENT 'AI简历诊断结果',
    is_default TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_user (user_id)
) ENGINE=InnoDB;

-- 5. 投递与候选人管道库 recruit_application
USE recruit_application;
CREATE TABLE IF NOT EXISTS job_application (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_id BIGINT NOT NULL,
    job_title VARCHAR(128) NOT NULL,
    company_id BIGINT NOT NULL,
    recruiter_id BIGINT NOT NULL,
    candidate_id BIGINT NOT NULL,
    candidate_name VARCHAR(64) NOT NULL,
    resume_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'SUBMITTED' COMMENT 'SUBMITTED/MATCHING/SCREENED/INTERVIEW_INVITED/AI_INTERVIEWING/EVALUATED/OFFER_SENT/HIRED/REJECTED',
    match_score DOUBLE DEFAULT NULL,
    match_detail_json JSON COMMENT 'AI人岗匹配多维评分与归因',
    match_engine VARCHAR(32) DEFAULT NULL COMMENT 'llm / fallback',
    hr_remark VARCHAR(500) DEFAULT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_candidate_job (candidate_id, job_id),
    UNIQUE KEY uk_idem (idempotency_key),
    INDEX idx_job_status (job_id, status),
    INDEX idx_company_status (company_id, status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS application_event_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    application_id BIGINT NOT NULL,
    event_id VARCHAR(128) NOT NULL UNIQUE,
    from_status VARCHAR(32) DEFAULT NULL,
    to_status VARCHAR(32) NOT NULL,
    operator VARCHAR(64) NOT NULL,
    remark VARCHAR(500) DEFAULT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_app (application_id)
) ENGINE=InnoDB;

-- 6. 面试与 Offer 库 recruit_interview
USE recruit_interview;
CREATE TABLE IF NOT EXISTS interview_session (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    application_id BIGINT NOT NULL,
    job_id BIGINT NOT NULL,
    job_title VARCHAR(128) NOT NULL,
    company_id BIGINT NOT NULL,
    recruiter_id BIGINT NOT NULL,
    candidate_id BIGINT NOT NULL,
    candidate_name VARCHAR(64) NOT NULL,
    interview_type VARCHAR(32) NOT NULL DEFAULT 'AI_INTERVIEW' COMMENT 'AI_INTERVIEW / HUMAN',
    status VARCHAR(32) NOT NULL DEFAULT 'INVITED' COMMENT 'INVITED / IN_PROGRESS / COMPLETED / CANCELLED',
    current_stage VARCHAR(32) NOT NULL DEFAULT 'OPENING',
    current_round INT NOT NULL DEFAULT 0,
    max_rounds INT NOT NULL DEFAULT 5,
    scheduled_at DATETIME DEFAULT NULL,
    messages_json JSON COMMENT '面试问答与追问记录',
    overall_score DOUBLE DEFAULT NULL,
    recommendation VARCHAR(32) DEFAULT NULL COMMENT 'STRONG_HIRE / HIRE / HOLD / NO_HIRE',
    evaluation_report_json JSON COMMENT 'AI面试综合评估报告',
    score_engine VARCHAR(32) DEFAULT NULL,
    callback_event_id VARCHAR(128) DEFAULT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_app (application_id),
    INDEX idx_candidate (candidate_id),
    INDEX idx_company (company_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS job_offer (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    application_id BIGINT NOT NULL UNIQUE,
    interview_id BIGINT DEFAULT NULL,
    job_id BIGINT NOT NULL,
    job_title VARCHAR(128) NOT NULL,
    company_id BIGINT NOT NULL,
    company_name VARCHAR(128) NOT NULL,
    candidate_id BIGINT NOT NULL,
    candidate_name VARCHAR(64) NOT NULL,
    salary_monthly_k INT NOT NULL,
    months_per_year INT NOT NULL DEFAULT 15,
    onboard_date DATE NOT NULL,
    offer_letter TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'SENT' COMMENT 'SENT / ACCEPTED / DECLINED / EXPIRED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_candidate (candidate_id),
    INDEX idx_company (company_id)
) ENGINE=InnoDB;

-- 7. 招聘会服务库 recruit_jobfair
USE recruit_jobfair;
CREATE TABLE IF NOT EXISTS job_fair (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(128) NOT NULL,
    theme VARCHAR(128) NOT NULL,
    city VARCHAR(64) NOT NULL,
    mode VARCHAR(32) NOT NULL DEFAULT 'ONLINE' COMMENT 'ONLINE / OFFLINE / HYBRID',
    start_time DATETIME NOT NULL,
    end_time DATETIME NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'UPCOMING' COMMENT 'UPCOMING / LIVE / ENDED',
    created_by BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS job_fair_registration (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    fair_id BIGINT NOT NULL,
    participant_type VARCHAR(32) NOT NULL COMMENT 'COMPANY / CANDIDATE',
    participant_id BIGINT NOT NULL,
    participant_name VARCHAR(128) NOT NULL,
    booth_no VARCHAR(32) DEFAULT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_fair_part (fair_id, participant_type, participant_id)
) ENGINE=InnoDB;

-- 8. 通知服务库 recruit_notification
USE recruit_notification;
CREATE TABLE IF NOT EXISTS notification_message (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id VARCHAR(128) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    category VARCHAR(32) NOT NULL COMMENT 'AUDIT / APPLICATION / INTERVIEW / OFFER / SYSTEM',
    title VARCHAR(128) NOT NULL,
    content TEXT NOT NULL,
    is_read TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_user_read (user_id, is_read)
) ENGINE=InnoDB;

-- 9. 数据分析服务库 recruit_analytics
USE recruit_analytics;
CREATE TABLE IF NOT EXISTS daily_funnel_metrics (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    metric_date DATE NOT NULL,
    company_id BIGINT NOT NULL DEFAULT 0 COMMENT '0表示全平台汇总',
    job_views INT NOT NULL DEFAULT 0,
    applications_count INT NOT NULL DEFAULT 0,
    screened_count INT NOT NULL DEFAULT 0,
    interviews_count INT NOT NULL DEFAULT 0,
    offers_count INT NOT NULL DEFAULT 0,
    hired_count INT NOT NULL DEFAULT 0,
    avg_match_score DOUBLE NOT NULL DEFAULT 0,
    ai_calls_total INT NOT NULL DEFAULT 0,
    ai_fallback_count INT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_date_company (metric_date, company_id)
) ENGINE=InnoDB;
