# 《职遇 JobMeet》系统架构与工程治理设计文档

## 1. 架构定位与语言边界

本工程严格践行**多语言异构微服务**最佳实践：
- **Java 21 + Spring Boot 3 + Spring Cloud Alibaba**：承担全部高并发业务微服务、API 网关、BFF 聚合、事务一致性、状态机约束、分布式幂等与消息编排（**不使用 Spring AI**）。
- **Python 3.11+ + FastAPI + LangChain + LangGraph** 负责大模型推理、向量计算、七个智能体的编排、知识检索与本地规则处理。

## 2. Nacos AP / CP 模式选型

| 场景 | 一致性模式 | 底层协议 | 工程原因 |
| :--- | :---: | :---: | :--- |
| 业务微服务临时实例注册 (`ephemeral=true`) | **AP** | Distro | 招聘高峰期需优先保障网关与 BFF 持续发现可用实例，允许短暂最终一致 |
| 网关限流规则、AI 超时阈值、降级开关配置 | **CP** | Raft | 配置中心变更必须强一致，避免不同实例读到冲突的超时/熔断参数引发雪崩 |

## 3. 投递状态机设计

投递服务通过 `ApplicationStatus` 校验状态转移。同步匹配直接从 `SUBMITTED` 进入 `SCREENED`，异步匹配经过 `MATCHING`。

```text
SUBMITTED ──► MATCHING ──► SCREENED ──► INTERVIEW_INVITED ──► AI_INTERVIEWING ──► EVALUATED ──► OFFER_SENT ──► HIRED
    │             │            │                │                    │                 │             │
    └─────────────┴────────────┴────────────────┴────────────────────┴─────────────────┴─────────────┴──► REJECTED
```

任何跳过前置环节（例如从未面试直接发 Offer）或从终态（`HIRED` / `REJECTED`）回退的请求都会被状态机拦截并返回业务错误码 `40901`。

## 4. 全链路幂等与回调防重

1. **简历投递幂等**依赖数据库的 `(candidate_id, job_id)` 和 `idempotency_key` 唯一索引。进程内的 `IdempotencyGuard` 用短时锁拦截重复请求。复用幂等键时，候选人和岗位必须同时匹配。
2. **AI 异步评分回调幂等**：Python AI Worker 完成人岗匹配或 AI 面试报告生成后，携带确定性 `eventId` 经由 Kafka 或内部回调接口（校验 `X-Internal-Token`）回写 Java 服务；Java 侧通过 `application_event_log.event_id` 唯一键保证同一事件多次投递只生效一次。

投递服务根据职位服务和简历服务的记录核对候选人、职位状态、招聘企业和技能。招聘方只可查看投递到本企业的简历。面试和 Offer 均验证关联投递，推进到已评估、已发 Offer、已入职时还会核对实际面试或 Offer 记录。

Kafka 模式下，生产者先保存 `MATCHING`，再发送事件。消费者在收到 HTTP 评分回调的成功响应之后提交对应偏移量，短时故障期间重复发送同一份评分。重连或进程重启可能重算未提交的消息，接收方以事件 ID 去重。报名、Offer 回复和投递状态变更在数据库事务内加行锁。面试邀约和面试答题使用实例内互斥锁，尚未验证多实例同时写入。

## 5. 「AI 判断 + 程序兜底」多级降级策略

1. **模型调用**使用 `LLM_API_KEY` 或 `DASHSCOPE_API_KEY`，默认接入百炼 `deepseek-v4.1-flash-1214`。对话请求及重试共享 25 秒，向量请求最多 12 秒。Pydantic 校验结构化输出，完整的模型结果标记为 `engine="llm"`。
2. **Python 规则引擎**在缺少密钥、超时或模型输出无效时接管，响应标记为 `degraded=true, engine="fallback"`。向量请求的异常和降级单独统计。管理端展示当前进程自启动以来的用量，重启会重置计数。
3. **Python 服务不可达时**，职位生成、搜索、投递匹配和预测可使用 Java 本地规则。简历诊断和正式面试返回 HTTP 503 与业务码 `50301`，保留原有诊断和面试进度，允许用户重试。
