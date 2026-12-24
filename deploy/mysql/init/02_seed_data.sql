-- ============================================================
-- 职遇 JobMeet — 演示种子数据
-- 演示账号密码均为: 123456 (BCrypt hash)
-- ============================================================

SET NAMES utf8mb4;

-- 1. 用户种子数据
USE recruit_user;
INSERT IGNORE INTO sys_user (id, username, password_hash, real_name, email, phone, role, company_id, status) VALUES
(1, 'hr_demo', '$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy.', '陈思语 (HRD)', 'hr@xingyun-ai.example', '13800138001', 'RECRUITER', 1, 1),
(2, 'cand_demo', '$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy.', '林知远', 'linzhiyuan@example.com', '13800138002', 'CANDIDATE', NULL, 1),
(3, 'admin', '$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy.', '平台风控管理员', 'admin@jobmeet.example', '13800138000', 'ADMIN', NULL, 1),
(4, 'hr_cloud', '$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy.', '周明轩 (招聘负责人)', 'hr@yunmai-tech.example', '13800138004', 'RECRUITER', 2, 1),
(5, 'hr_deep', '$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy.', '苏婉清 (技术招聘经理)', 'hr@shenqing-ai.example', '13800138005', 'RECRUITER', 3, 1),
(6, 'cand_xu', '$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy.', '许明哲', 'xumingzhe@example.com', '13800138006', 'CANDIDATE', NULL, 1),
(7, 'cand_shen', '$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy.', '沈清禾', 'shenqinghe@example.com', '13800138007', 'CANDIDATE', NULL, 1);

-- 2. 企业种子数据
USE recruit_company;
INSERT IGNORE INTO company (id, name, short_name, industry, scale, city, address, website, license_no, description, owner_user_id, audit_status, audit_remark, risk_level) VALUES
(1, '星云智创科技有限公司', '星云智创', '人工智能 / 企业服务', '500-999人', '北京', '北京市海淀区中关村软件园二期', 'https://xingyun-ai.example.com', '91110108MA01XY0001', '专注企业级多智能体平台与云原生中间件研发，服务超 300 家金融与互联网客户。', 1, 'APPROVED', '资质核验通过', 'LOW'),
(2, '云脉数科有限公司', '云脉数科', '大数据 / 云计算', '100-499人', '上海', '上海市浦东新区张江科学城', 'https://yunmai-tech.example.com', '91310115MA01YM0002', '提供高并发实时数仓与 AI 检索中台解决方案。', 4, 'PENDING', '待管理端人工复核营业执照', 'LOW'),
(3, '深擎云智科技有限公司', '深擎云智', '人工智能 / 云计算', '500-999人', '杭州', '杭州市余杭区未来科技城 EFC 欧美金融城', 'https://shenqing-ai.example.com', '91330110MA01SQ0003', '深耕云原生大模型工程平台与智能搜索基础设施，在杭州与南京设有双研发中心。', 5, 'APPROVED', '营业执照与统一社会信用代码核验一致', 'LOW');

-- 3. 职位与意图词典种子数据
USE recruit_job;
INSERT IGNORE INTO job_posting (id, company_id, company_name, recruiter_id, title, category, city, salary_min, salary_max, experience_years, education, skills_json, description, requirements, ai_persona_json, status, headcount, view_count) VALUES
(101, 1, '星云智创科技有限公司', 1, 'AI应用与智能体开发工程师', 'AI/大模型', '北京', 25, 40, '3-5年', '本科',
 '["Python", "LangGraph", "LangChain", "FastAPI", "RAG", "Elasticsearch", "Kafka"]',
 '负责企业级多智能体（Multi-Agent）工作流设计与工程化落地，搭建高可用的意图识别、语义检索与智能评估系统。',
 '1. 熟练掌握 Python、FastAPI 及 LangChain/LangGraph 编排框架；\n2. 具备 RAG、向量检索、Tool Calling 生产落地经验；\n3. 理解超时隔离、降级兜底与结构化输出校验；\n4. 有 Java 微服务协同经验者加分。',
 '{"skillWeight":0.5,"experienceWeight":0.25,"educationWeight":0.15,"domainWeight":0.1,"coreSkills":["Python","LangGraph","FastAPI","RAG","Elasticsearch"]}',
 'OPEN', 3, 286),
(102, 1, '星云智创科技有限公司', 1, '高级 Java 微服务开发工程师（AI 平台方向）', '后端开发', '北京', 22, 35, '3-5年', '本科',
 '["Java", "Spring Boot", "Spring Cloud Alibaba", "Nacos", "Kafka", "Redis", "MySQL"]',
 '负责智能招聘平台核心交易链路与微服务底座研发，包括网关治理、BFF 聚合、状态机引擎及 AI 异步任务调度中心。',
 '1. 精通 Java 21 / Spring Boot 3 / Spring Cloud Alibaba；\n2. 熟悉 Nacos AP/CP、分布式幂等、Kafka 消息可靠投递与降级策略；\n3. 具备高并发系统调优与跨语言 AI 服务集成经验。',
 '{"skillWeight":0.5,"experienceWeight":0.3,"educationWeight":0.1,"domainWeight":0.1,"coreSkills":["Java","Spring Cloud Alibaba","Nacos","Kafka","Redis"]}',
 'OPEN', 2, 194),
(103, 1, '星云智创科技有限公司', 1, 'RAG 与语义搜索算法工程师', '搜索/推荐', '上海', 28, 45, '3-5年', '硕士',
 '["Python", "Elasticsearch", "Embedding", "RAG", "向量检索", "NLP"]',
 '负责招聘场景意图分类、行业词典归一化及稠密向量 + BM25 混合召回排序架构优化。',
 '1. 熟悉主流中文 Embedding 模型与 ES dense_vector 检索；\n2. 熟悉意图识别、实体抽取与 Query 改写；\n3. 具备线上低延迟优化经验。',
 '{"skillWeight":0.55,"experienceWeight":0.25,"educationWeight":0.15,"domainWeight":0.05,"coreSkills":["Python","Elasticsearch","Embedding","RAG"]}',
 'OPEN', 2, 142),
(107, 1, '星云智创科技有限公司', 1, 'AI Agent 研发实习生（2027届校招）', 'AI/大模型', '北京', 6, 10, '实习/应届', '本科',
 '["Python", "FastAPI", "LangChain", "RAG", "Git"]',
 '面向 2027 届计算机及相关专业在校生，参与多智能体评测平台、Prompt 工作流编排及知识库检索模块研发，表现优异可直接发放校招转正 Offer。',
 '1. 2027 届本科及以上在读，每周可实习 4 天及以上，持续 3 个月；\n2. 熟悉 Python 或 Java 至少一门语言，了解大模型 API 与 RAG 基础原理；\n3. 具备良好代码规范与工程动手能力。',
 '{"skillWeight":0.45,"experienceWeight":0.15,"educationWeight":0.25,"domainWeight":0.15,"coreSkills":["Python","FastAPI","LangChain","RAG"]}',
 'OPEN', 4, 168),
(108, 3, '深擎云智科技有限公司', 5, 'Java 与大模型应用开发实习生（2027届校招）', '后端开发', '南京', 6, 9, '实习/应届', '本科',
 '["Java", "Spring Boot", "Python", "RAG", "Redis", "MySQL"]',
 '深擎云智南京研发中心 2027 届校招实习专场：参与企业级 AI 知识助手的 Java 微服务后端与大模型调用链路开发，导师一对一带教。',
 '1. 计算机、软件工程等相关专业在读研究生或本科生，每周到岗 4 天以上；\n2. 扎实掌握 Java 基础、Spring Boot 与 MySQL/Redis；\n3. 对大模型应用、智能体工程有浓厚兴趣或校园项目经验者优先。',
 '{"skillWeight":0.45,"experienceWeight":0.15,"educationWeight":0.25,"domainWeight":0.15,"coreSkills":["Java","Spring Boot","Python","RAG","Redis"]}',
 'OPEN', 3, 124),
(109, 3, '深擎云智科技有限公司', 5, '云原生与分布式系统研发工程师', '后端开发', '杭州', 24, 38, '3-5年', '本科',
 '["Java", "Kubernetes", "Docker", "Kafka", "Redis", "Spring Cloud"]',
 '负责大模型推理调度平台与高并发微服务网关建设，保障多集群弹性伸缩、限流熔断与全链路可观测性。',
 '1. 3 年以上分布式系统研发经验，熟悉 Java 或 Go 与云原生架构；\n2. 熟悉 Kubernetes、Docker、Kafka 及高可用容灾设计；\n3. 具备性能剖析与线上故障复盘经验。',
 '{"skillWeight":0.5,"experienceWeight":0.25,"educationWeight":0.15,"domainWeight":0.1,"coreSkills":["Java","Kubernetes","Docker","Kafka","Redis"]}',
 'OPEN', 2, 116);

INSERT IGNORE INTO intent_dictionary (dict_type, canonical_term, synonyms_json, weight, enabled) VALUES
('SKILL', 'Java', '["java", "jvm", "spring", "spring boot", "springboot", "spring cloud", "微服务"]', 1.2, 1),
('SKILL', 'Python', '["python", "py", "fastapi", "langchain", "langgraph"]', 1.2, 1),
('SKILL', 'Agent', '["agent", "智能体", "ai应用", "大模型应用", "llm", "rag", "mcp"]', 1.5, 1),
('SKILL', 'Elasticsearch', '["es", "elasticsearch", "检索", "搜索引擎", "向量检索"]', 1.1, 1),
('SKILL', 'Kafka', '["kafka", "mq", "消息队列", "rabbitmq"]', 1.0, 1),
('CITY', '北京', '["北京", "bj", "帝都", "海淀", "朝阳"]', 1.0, 1),
('CITY', '上海', '["上海", "sh", "魔都", "张江", "浦东"]', 1.0, 1),
('CITY', '南京', '["南京", "nj", "建邺", "江宁"]', 1.0, 1),
('CITY', '深圳', '["深圳", "sz", "南山", "福田"]', 1.0, 1),
('CITY', '杭州', '["杭州", "hz", "余杭", "滨江"]', 1.0, 1);

-- 4. 简历种子数据
USE recruit_resume;
INSERT IGNORE INTO candidate_resume (id, user_id, full_name, target_role, city, experience_years, education, expected_salary_min, expected_salary_max, skills_json, summary, experiences_json, raw_text, ai_diagnosis_score, ai_diagnosis_json, is_default) VALUES
(201, 2, '林知远', 'AI应用与智能体开发工程师', '北京', 4, '本科', 26, 36,
 '["Java", "Spring Cloud Alibaba", "Python", "FastAPI", "LangGraph", "LangChain", "Redis", "Kafka", "Elasticsearch"]',
 '4年分布式后端与 AI 应用工程化经验，计算机科学与技术本科，主导过 Spring Cloud Alibaba 微服务与 Python LangGraph 智能体混合架构落地，熟悉意图搜索、状态机幂等与多级降级方案。',
 '[{"company":"智帆云科技","role":"高级后端 & AI 工程师","period":"2023.04 - 至今","highlights":"主导搭建基于 Spring Cloud Alibaba + FastAPI/LangGraph 的企业智能客服与知识库系统，接入 ES 混合检索与 Kafka 异步评分回调，P99 延迟降低 42%，LLM 故障自动降级可用率 99.95%。"},{"company":"晨光互联","role":"Java 微服务开发工程师","period":"2021.07 - 2023.03","highlights":"负责订单网关与核心微服务模块开发，落地 Redis 分布式幂等与 Sentinel 熔断保护。"}]',
 '林知远 | 4年经验 | 北京 | 本科（计算机科学与技术） | 期望薪资 26-36K\n核心技能：Java, Spring Cloud Alibaba, Python, FastAPI, LangGraph, LangChain, Redis, Kafka, Elasticsearch\n\n工作经历：\n1. 智帆云科技 · 高级后端 & AI 工程师（2023.04 - 至今）：主导搭建基于 Spring Cloud Alibaba + FastAPI/LangGraph 的企业智能客服与知识库系统，接入 ES 混合检索与 Kafka 异步评分回调，P99 延迟降低 42%，LLM 故障自动降级可用率 99.95%。\n2. 晨光互联 · Java 微服务开发工程师（2021.07 - 2023.03）：负责订单网关与核心微服务模块开发，落地 Redis 分布式幂等与 Sentinel 熔断保护。',
 89,
 '{"score":89,"strengths":["技术栈覆盖全面，识别到 9 项核心技能（Java、Spring Cloud Alibaba、Python、FastAPI、LangGraph 等），与目标岗位高度契合。","项目经历包含明确量化指标（P99 延迟降低 42%、降级可用率 99.95%），工程说服力强。"],"issues":["可进一步补充大规模向量索引分片与召回评测基准（如 Recall@K / MRR）。"],"suggestions":["建议将智能体编排与微服务异步回调的核心架构亮点置顶，突出个人主导职责。"]}',
 1),
(202, 6, '许明哲', 'AI应用与智能体开发工程师', '北京', 5, '硕士', 30, 42,
 '["Python", "LangGraph", "FastAPI", "RAG", "Elasticsearch", "Kafka", "Java"]',
 '5年 AI 平台与后端架构经验，主导过千万级文档 RAG 检索平台与企业 Multi-Agent 调度中台上线。',
 '[{"company":"极光智算","role":"资深 AI 工程架构师","period":"2022.03 - 至今","highlights":"设计多智能体任务编排与工具调用安全网关，支撑日均 120 万次推理请求。"}]',
 '许明哲 | 5年经验 | 北京 | 硕士 | 期望薪资 30-42K\n主导千万级文档 RAG 混合检索与 Multi-Agent 编排平台研发，支撑日均 120 万次推理请求。',
 92, NULL, 1),
(203, 7, '沈清禾', 'RAG 与语义搜索算法工程师', '上海', 3, '硕士', 28, 40,
 '["Python", "Elasticsearch", "Embedding", "RAG", "NLP", "向量检索"]',
 '3年搜索推荐与语义召回算法经验，专注中文 Embedding 微调与 BM25 + 稠密向量重排优化。',
 '[{"company":"星图搜索","role":"搜索算法工程师","period":"2023.06 - 至今","highlights":"优化招聘意图识别与 Query 改写模型，核心岗位搜索点击率提升 18.6%。"}]',
 '沈清禾 | 3年经验 | 上海 | 硕士 | 期望薪资 28-40K\n专注招聘意图识别、词典归一化与 ES 向量混合召回重排，搜索点击率提升 18.6%。',
 87, NULL, 1);

-- 5. 投递种子数据
USE recruit_application;
INSERT IGNORE INTO job_application (id, job_id, job_title, company_id, recruiter_id, candidate_id, candidate_name, resume_id, status, match_score, match_detail_json, match_engine, idempotency_key) VALUES
(301, 101, 'AI应用与智能体开发工程师', 1, 1, 2, '林知远', 201, 'SCREENED', 91.5,
 '{"overallScore":91.5,"skillScore":94,"experienceScore":90,"educationScore":88,"matchedSkills":["Python","LangGraph","LangChain","FastAPI","Elasticsearch","Kafka"],"missingSkills":["RAG"],"recommendation":"STRONG_RECOMMEND","strengths":["具备 LangGraph + FastAPI + ES 生产落地经验","同时熟悉 Java 微服务协同与异步回调架构"],"gaps":["可进一步补充大规模向量索引调优指标"],"summary":"高度匹配核心技术栈与工程落地要求，建议直接发起 AI 面试。"}',
 'fallback', 'seed-app-2-101'),
(305, 102, '高级 Java 微服务开发工程师（AI 平台方向）', 1, 1, 2, '林知远', 201, 'OFFER_SENT', 88.5,
 '{"overallScore":88.5,"skillScore":92,"experienceScore":88,"educationScore":86,"matchedSkills":["Java","Spring Cloud Alibaba","Kafka","Redis"],"missingSkills":["Nacos","MySQL"],"recommendation":"STRONG_RECOMMEND","strengths":["具备 Spring Cloud Alibaba、Redis 与 Kafka 生产调优经验","熟悉跨语言 AI 服务异步集成"],"gaps":["建议面试确认 Nacos 集群治理细节"],"summary":"候选人【林知远】与岗位【高级 Java 微服务开发工程师（AI 平台方向）】综合匹配度 88.5 分（强烈推荐）。"}',
 'fallback', 'seed-app-2-102'),
(306, 103, 'RAG 与语义搜索算法工程师', 1, 1, 7, '沈清禾', 203, 'EVALUATED', 86.0,
 '{"overallScore":86.0,"skillScore":90,"experienceScore":84,"educationScore":92,"matchedSkills":["Python","Elasticsearch","Embedding","RAG","NLP","向量检索"],"missingSkills":[],"recommendation":"STRONG_RECOMMEND","strengths":["硕士学历且完整覆盖 RAG、Embedding 与 ES 向量检索要求","具备搜索点击率提升 18.6% 的实战成果"],"gaps":["可进一步核验高并发线上延迟压测经验"],"summary":"候选人【沈清禾】与岗位【RAG 与语义搜索算法工程师】综合匹配度 86.0 分（强烈推荐）。"}',
 'fallback', 'seed-app-7-103'),
(307, 101, 'AI应用与智能体开发工程师', 1, 1, 6, '许明哲', 202, 'HIRED', 90.0,
 '{"overallScore":90.0,"skillScore":93,"experienceScore":92,"educationScore":94,"matchedSkills":["Python","LangGraph","FastAPI","RAG","Elasticsearch","Kafka"],"missingSkills":["LangChain"],"recommendation":"STRONG_RECOMMEND","strengths":["5 年 AI 平台架构经验，完整主导千万级 RAG 与多智能体中台"],"gaps":["核心指标无明显短板"],"summary":"候选人【许明哲】与岗位【AI应用与智能体开发工程师】综合匹配度 90.0 分（强烈推荐）。"}',
 'fallback', 'seed-app-6-101');

INSERT IGNORE INTO application_event_log (application_id, event_id, from_status, to_status, operator, remark) VALUES
(301, 'seed-evt-301-1', NULL, 'SUBMITTED', 'cand_demo', '候选人提交简历投递'),
(301, 'seed-evt-301-2', 'SUBMITTED', 'SCREENED', 'ai-matching-agent', 'AI 人岗匹配评估完成，综合分 91.5'),
(305, 'seed-evt-305-1', NULL, 'SUBMITTED', 'cand_demo', '候选人提交简历投递'),
(305, 'seed-evt-305-2', 'SUBMITTED', 'SCREENED', 'ai-matching-agent', 'AI 人岗匹配评估完成，综合分 88.5'),
(305, 'seed-evt-305-3', 'SCREENED', 'INTERVIEW_INVITED', 'hr_demo', '初筛通过，发起 AI 技术面试'),
(305, 'seed-evt-305-4', 'INTERVIEW_INVITED', 'AI_INTERVIEWING', 'cand_demo', '候选人进入 AI 面试房间'),
(305, 'seed-evt-305-5', 'AI_INTERVIEWING', 'EVALUATED', 'ai-interview-agent', 'AI 面试评估完成，综合分 84.0'),
(305, 'seed-evt-305-6', 'EVALUATED', 'OFFER_SENT', 'hr_demo', '正式录用 Offer 已发送，等待候选人确认'),
(306, 'seed-evt-306-1', NULL, 'SUBMITTED', 'cand_shen', '候选人提交简历投递'),
(306, 'seed-evt-306-2', 'SUBMITTED', 'SCREENED', 'ai-matching-agent', 'AI 人岗匹配评估完成，综合分 86.0'),
(306, 'seed-evt-306-3', 'SCREENED', 'EVALUATED', 'hr_demo', '完成 AI 面试并确认评估报告，待发 Offer'),
(307, 'seed-evt-307-1', NULL, 'SUBMITTED', 'cand_xu', '候选人提交简历投递'),
(307, 'seed-evt-307-2', 'SUBMITTED', 'HIRED', 'hr_demo', '候选人已接受 Offer 并确认入职');

-- 6. 面试与 Offer 种子数据
USE recruit_interview;
INSERT IGNORE INTO interview_session (id, application_id, job_id, job_title, company_id, recruiter_id, candidate_id, candidate_name, interview_type, status, current_stage, current_round, max_rounds, messages_json, overall_score, recommendation, evaluation_report_json, score_engine) VALUES
(401, 305, 102, '高级 Java 微服务开发工程师（AI 平台方向）', 1, 1, 2, '林知远', 'AI_INTERVIEW', 'COMPLETED', 'CLOSING', 3, 3,
 '[{"role":"interviewer","stage":"OPENING","content":"你好，欢迎参加【高级 Java 微服务开发工程师（AI 平台方向）】AI 技术面试！请先简要介绍你的核心技术栈与代表项目。"},{"role":"candidate","stage":"OPENING","content":"我有 4 年 Java 微服务与 AI 工程落地经验，近期主导基于 Spring Cloud Alibaba + FastAPI/LangGraph 的企业知识库与智能客服平台，实现了 P99 延迟降低 42%。","score":85},{"role":"interviewer","stage":"FUNDAMENTALS","content":"在微服务调用 AI 评估服务时，你如何设计超时隔离、幂等回调与故障降级兜底？"},{"role":"candidate","stage":"FUNDAMENTALS","content":"网关与下游采用分段超时预算，投递与评分回调以 eventId 唯一索引和 Redis 分布式锁保证幂等，当外部 LLM 超时或限流时 15 秒内自动熔断并切换至本地规则引擎兜底。","score":84},{"role":"interviewer","stage":"ARCHITECTURE","content":"如果业务峰值流量扩大 5 倍，你会如何借助 Kafka 与 Redis 保障状态机流转的一致性与吞吐？"},{"role":"candidate","stage":"ARCHITECTURE","content":"通过 Kafka 按 applicationId 分区顺序消费解耦异步评估，配合数据库状态机前置校验与乐观锁防并发跃迁，Redis 缓存热点职位与意图词典分担读压。","score":83}]',
 84.0, 'HIRE',
 '{"overallScore":84.0,"technicalDepth":86.0,"architectureDesign":83.0,"communication":85.0,"problemSolving":82.0,"recommendation":"HIRE","highlights":["完成全部 3 轮面试评估，平均得分 84.0 分","在高并发微服务治理、幂等回调与降级兜底设计方面具备清晰实战经验"],"risks":["建议终面结合生产监控案例进一步核验 JVM 与数据库慢查询调优细节"],"summary":"候选人【林知远】完成【高级 Java 微服务开发工程师（AI 平台方向）】AI 面试，综合得分 84.0 分，建议结论：建议录用。"}',
 'fallback'),
(402, 306, 103, 'RAG 与语义搜索算法工程师', 1, 1, 7, '沈清禾', 'AI_INTERVIEW', 'COMPLETED', 'CLOSING', 3, 3,
 '[{"role":"interviewer","stage":"OPENING","content":"你好，请结合项目分享你在 RAG 与中文语义检索中的核心优化实践。"},{"role":"candidate","stage":"OPENING","content":"我在星图搜索负责招聘意图识别与混合召回，结合行业同义词词典归一化与 BM25 + dense_vector 融合重排，将搜索点击率提升了 18.6%。","score":83},{"role":"interviewer","stage":"FUNDAMENTALS","content":"如何缓解向量检索中长尾技能缩写误召回与语义漂移问题？"},{"role":"candidate","stage":"FUNDAMENTALS","content":"通过词边界正则+实体词典前置消歧，并对硬条件（城市、薪资区间）使用结构化 Filter 过滤，再结合 Cross-Encoder 精排控制误召回。","score":82}]',
 82.5, 'HIRE',
 '{"overallScore":82.5,"technicalDepth":84.0,"architectureDesign":81.0,"communication":83.0,"problemSolving":82.0,"recommendation":"HIRE","highlights":["搜索召回与词典消歧思路清晰，具备量化业务收益"],"risks":["建议进一步确认超大规模向量索引内存成本优化经验"],"summary":"候选人【沈清禾】完成【RAG 与语义搜索算法工程师】AI 面试，综合得分 82.5 分，建议结论：建议录用。"}',
 'fallback'),
(403, 307, 101, 'AI应用与智能体开发工程师', 1, 1, 6, '许明哲', 'AI_INTERVIEW', 'COMPLETED', 'CLOSING', 3, 3,
 '[{"role":"interviewer","stage":"OPENING","content":"请介绍你主导的最具挑战性的多智能体工程化项目。"},{"role":"candidate","stage":"OPENING","content":"主导建设企业级 Multi-Agent 编排中台，基于 LangGraph 状态图管理任务流转，接入 Tool Calling 鉴权沙箱与全链路 Trace 可观测，日均稳定承载 120 万次请求。","score":89}]',
 89.0, 'STRONG_HIRE',
 '{"overallScore":89.0,"technicalDepth":91.0,"architectureDesign":90.0,"communication":87.0,"problemSolving":88.0,"recommendation":"STRONG_HIRE","highlights":["具备大规模 Multi-Agent 平台架构与高可用治理实战能力"],"risks":["整体表现稳健，无显著技术短板"],"summary":"候选人【许明哲】完成【AI应用与智能体开发工程师】AI 面试，综合得分 89.0 分，建议结论：强烈推荐录用。"}',
 'fallback');

INSERT IGNORE INTO job_offer (id, application_id, interview_id, job_id, job_title, company_id, company_name, candidate_id, candidate_name, salary_monthly_k, months_per_year, onboard_date, offer_letter, status) VALUES
(601, 305, 401, 102, '高级 Java 微服务开发工程师（AI 平台方向）', 1, '星云智创科技有限公司', 2, '林知远', 30, 15, '2027-01-15',
 '尊敬的 林知远：恭喜您通过【高级 Java 微服务开发工程师（AI 平台方向）】全部面试考核，诚邀您加入星云智创科技有限公司，薪酬方案为 30K × 15 薪，期待与您共创企业级 AI 平台！', 'SENT'),
(602, 307, 403, 101, 'AI应用与智能体开发工程师', 1, '星云智创科技有限公司', 6, '许明哲', 34, 15, '2027-01-10',
 '尊敬的 许明哲：恭喜您通过【AI应用与智能体开发工程师】面试考核，诚邀您加入星云智创科技有限公司，薪酬方案为 34K × 15 薪。', 'ACCEPTED');

-- 7. 招聘会种子数据
USE recruit_jobfair;
INSERT IGNORE INTO job_fair (id, title, theme, city, mode, start_time, end_time, description, status, created_by) VALUES
(501, '2026 冬季 AI 智能体与云原生人才专场招聘会', 'AI Agent · Spring Cloud · RAG 专场', '北京', 'HYBRID', '2026-12-26 09:30:00', '2026-12-28 18:00:00', '汇聚一线 AI 工程化团队，支持现场投递与 AI 面试快速通道。', 'UPCOMING', 3),
(502, '2027 届高校 AI 与软件工程春季校招双选会', '2027 校招 · 实习转正 · Java / 大模型', '全国线上', 'ONLINE', '2026-12-24 09:00:00', '2027-01-15 18:00:00', '面向 2027 届高校毕业生与实习生，在线直聊技术面试官并体验 AI 模拟面试。', 'LIVE', 3);

INSERT IGNORE INTO job_fair_registration (fair_id, participant_type, participant_id, participant_name, booth_no) VALUES
(501, 'COMPANY', 1, '星云智创科技有限公司', 'A-01'),
(502, 'COMPANY', 3, '深擎云智科技有限公司', 'B-06');

-- 8. 通知种子数据
USE recruit_notification;
INSERT IGNORE INTO notification_message (event_id, user_id, category, title, content, is_read) VALUES
('seed-notif-1', 2, 'APPLICATION', '简历智能匹配初筛通过', '您投递的【星云智创 · AI应用与智能体开发工程师】AI 综合匹配度 91.5 分，已进入候选人优先队列。', 0),
('seed-notif-3', 2, 'OFFER', '收到星云智创正式录用 Offer', '恭喜您通过【高级 Java 微服务开发工程师（AI 平台方向）】面试，已收到 30K × 15 薪正式 Offer，请前往个人中心确认。', 0),
('seed-notif-2', 1, 'APPLICATION', '新候选人高匹配度推荐', '候选人林知远投递了【AI应用与智能体开发工程师】，AI 评估 91.5 分，可点击发起 AI 面试邀约。', 0);

-- 9. 漏斗统计种子数据（与业务实时明细口径完全对齐）
USE recruit_analytics;
INSERT IGNORE INTO daily_funnel_metrics (metric_date, company_id, job_views, applications_count, screened_count, interviews_count, offers_count, hired_count, avg_match_score, ai_calls_total, ai_fallback_count) VALUES
('2026-12-18', 1, 96,  1, 1, 1, 1, 1, 90.0, 18, 0),
('2026-12-19', 1, 112, 0, 0, 0, 0, 0, 90.0, 14, 0),
('2026-12-20', 1, 128, 1, 1, 1, 0, 0, 88.0, 22, 1),
('2026-12-21', 1, 142, 1, 1, 1, 1, 0, 88.2, 24, 0),
('2026-12-22', 1, 150, 0, 0, 0, 0, 0, 88.5, 19, 0),
('2026-12-23', 1, 162, 1, 1, 0, 0, 0, 89.0, 27, 1),
('2026-12-21', 3, 70,  0, 0, 0, 0, 0, 0.0,  6,  0),
('2026-12-22', 3, 82,  0, 0, 0, 0, 0, 0.0,  8,  0),
('2026-12-23', 3, 88,  0, 0, 0, 0, 0, 0.0,  9,  0);
