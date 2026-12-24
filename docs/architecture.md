# 《职遇 JobMeet》系统架构与工程治理设计文档

## 1. 架构定位与语言边界

本工程严格践行**多语言异构微服务**最佳实践：
- **Java 21 + Spring Boot 3 + Spring Cloud Alibaba**：承担全部高并发业务微服务、API 网关、BFF 聚合、事务一致性、状态机约束、分布式幂等与消息编排（**不使用 Spring AI**）。
- **Python 3.12+ + FastAPI + LangChain + LangGraph**：独立承担大模型推理、Embedding 向量计算、7 套生产级智能体编排、RAG 知识检索与确定性规则兜底。

## 2. Nacos AP / CP 模式选型

| 场景 | 一致性模式 | 底层协议 | 工程原因 |
| :--- | :---: | :---: | :--- |
| 业务微服务临时实例注册 (`ephemeral=true`) | **AP** | Distro | 招聘高峰期需优先保障网关与 BFF 持续发现可用实例，允许短暂最终一致 |
| 网关限流规则、AI 超时阈值、降级开关配置 | **CP** | Raft | 配置中心变更必须强一致，避免不同实例读到冲突的超时/熔断参数引发雪崩 |

## 3. 投递状态机设计

核心状态转移受 `ApplicationStateMachine` 强制校验：

```text
SUBMITTED ──► MATCHING ──► SCREENED ──► INTERVIEW_INVITED ──► AI_INTERVIEWING ──► EVALUATED ──► OFFER_SENT ──► HIRED
    │             │            │                │                    │                 │             │
    └─────────────┴────────────┴────────────────┴────────────────────┴─────────────────┴─────────────┴──► REJECTED
```

任何跳过前置环节（例如从未面试直接发 Offer）或从终态（`HIRED` / `REJECTED`）回退的请求都会被状态机拦截并返回业务错误码 `40901`。

## 4. 全链路幂等与回调防重

1. **简历投递幂等**：数据库 `(candidate_id, job_id)` 唯一索引 + `idempotency_key` 唯一索引 + Redis `SETNX` 短时互斥锁，确保高并发连点不产生脏投递。
2. **AI 异步评分回调幂等**：Python AI Worker 完成人岗匹配或 AI 面试报告生成后，携带确定性 `eventId` 经由 Kafka 或内部回调接口（校验 `X-Internal-Token`）回写 Java 服务；Java 侧通过 `application_event_log.event_id` 唯一键保证同一事件多次投递只生效一次。

## 5. 「AI 判断 + 程序兜底」多级降级策略

1. **一级（LLM 模式）**：配置 `LLM_API_KEY` 后，LangGraph 调用 OpenAI 兼容协议大模型执行推理，结果经 Pydantic v2 Schema 严格校验。
2. **二级（确定性兜底引擎）**：当未配置密钥、LLM 响应超时（默认 15s）或返回格式非法时，Python 层自动切换至 `app/fallback/engine.py`，基于 Redis 行业词典、规则权重矩阵与分层题库生成确定性结构化输出，并标记 `degraded=true, engine="fallback"`。
3. **三级（Java 侧熔断降级）**：当 Python AI 服务本身不可达时，Java 微服务捕获超时/连接异常，返回本地规则兜底结果或保持异步待重试状态，确保核心招聘交易链路不雪崩。
