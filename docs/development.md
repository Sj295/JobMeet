# 开发与测试

[项目首页](../README.md) · [本地体验](getting-started.md) · [系统设计](architecture.md) · [联调记录](integration-check.md)

## 开发环境

三端界面使用 Vue 3，Spring Boot 微服务管理职位、投递和面试记录，FastAPI 与 LangGraph 负责编排七个 AI 智能体。

首次运行请按[启动应用](getting-started.md#启动应用)准备依赖和演示数据库。Java 启动脚本使用独立的 JAR 副本，重新打包后需重启应用加载新代码。模型密钥只交给服务端，避免将密钥写入前端、日志或提交到 Git。仓库提供 [`.env.example`](../.env.example) 作为配置模板。

## 本地校验

```bash
make verify
```

该命令运行 Python 和 Java 测试，以及三个 Vue 前端的类型检查与生产构建。需要单独运行时，使用 `make ai-test`、`make java-test` 或 `make front-build`。

## 验证真实模型

以下命令使用当前运行的三个前端代理和后端服务。请先[接入百炼](getting-started.md#接入百炼)，并确认连接的是可写入的演示库。需要与已有数据隔离时，使用[临时数据库](#在临时数据库复测)。

```bash
ai-service/.venv/bin/python scripts/e2e-verify.py --bailian
```

[联调脚本](../scripts/e2e-verify.py)会更新演示企业和词典，写入合成简历 `TEST-ONLY`、职位、投递、面试及 Offer，调用百炼并消耗额度。脚本会核对各步骤的引擎、面试回调、三端工作台完整性、响应模型和用量增量。运行期间避免并发调用，以免干扰统计。使用其他本机端口时，可加 `--port-offset 10000` 对应 `15173–15175`。

## 在临时数据库复测

完成依赖安装、Java 打包后，在根目录运行以下命令。测试会创建独立 MySQL 和 Redis 容器，启动一套本地服务，结束时关闭并清理。脚本使用本机已缓存的 `mysql:8.4`、`redis:7.4-alpine` 镜像。默认使用规则模式，覆盖登录、三端业务接口、并发、数据隔离和服务停机恢复。

```bash
ai-service/.venv/bin/python scripts/regression/run.py
```

按需追加以下参数，可以组合使用。

| 参数 | 额外验证与依赖 |
| --- | --- |
| `--browser` | 在 Chrome 中检查三种窗口宽度、招聘流程和招聘会。Node 需能加载 `playwright-core` |
| `--kafka` | 使用本机 `apache/kafka:3.7.1`，检查异步匹配、重复通知和回调恢复 |
| `--nacos` | 使用本机 `nacos/nacos-server:v2.3.2-slim`，检查 Java 服务注册和健康状态 |
| `--bailian` | 从终端读取 `DASHSCOPE_API_KEY`，另用合成样本跑真实模型，会消耗额度 |

测试端口为 `13306`、`16379`、`15173–15175`、`18080–18081`、`18200` 和 `28101–28109`。Kafka 另用 `19092`，Nacos 另用 `18848` 和 `19848`。测试服务日志保存在 `.runtime-logs/regression/`。详见[联调记录](integration-check.md)。

## 招聘会数据兼容

招聘会服务首次启动会在 `recruit_jobfair` 库中[补建两张附表](../backend-java/recruit-jobfair-service/src/main/resources/jobfair-policy.sql)，保存场地、报名名额、截止时间和参展审核状态。旧报名保留原展位，缺少审核记录的报名按已通过处理。待审核的企业占用名额，驳回后释放名额，通过后分配展位。

## 顺着一次投递读代码

1. [Vue 三端](../frontend) 通过网关提交请求，工作台由 [BFF](../backend-java/recruit-bff) 聚合数据。
2. [投递服务](../backend-java/recruit-application-service) 校验重复提交和状态流转，调用 [人岗匹配](../ai-service/app/agents/matching_agent.py) 分析简历与岗位的差距。
3. [面试服务](../backend-java/recruit-interview-service) 保存每轮问答，[面试智能体](../ai-service/app/agents/interview_agent.py) 处理追问与评估。
4. [模型适配层](../ai-service/app/core/llm_factory.py) 校验结构化输出。模型不可用时，[规则引擎](../ai-service/app/fallback/engine.py) 接手，管理端可以看到降级次数。

## 协作参考

需要准备任务说明或合并请求时，可使用[任务与评审模板](hifox-workflow-template.md)。
