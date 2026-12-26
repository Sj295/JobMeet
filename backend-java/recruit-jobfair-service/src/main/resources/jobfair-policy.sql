-- 通过附表兼容已有演示库。缺少附表记录的历史报名保持通过状态。
CREATE TABLE IF NOT EXISTS job_fair_policy (
    fair_id BIGINT PRIMARY KEY,
    address VARCHAR(512),
    registration_deadline DATETIME,
    company_limit INT,
    candidate_limit INT,
    need_audit BOOLEAN,
    FOREIGN KEY (fair_id) REFERENCES job_fair(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS job_fair_review (
    registration_id BIGINT PRIMARY KEY,
    review_status VARCHAR(16),
    FOREIGN KEY (registration_id) REFERENCES job_fair_registration(id)
) ENGINE=InnoDB;
