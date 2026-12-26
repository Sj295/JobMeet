![职遇 JobMeet · 从一句话找工作，到下一次见面](docs/cover.svg)

## 项目概览

**职遇 JobMeet** 是一个 AI 辅助招聘平台，把求职、招聘和运营三个工作台连在一起。求职者可以用自己的话描述理想岗位，跟踪从投递到 Offer 的进度。招聘团队可以发布职位、查看匹配依据、安排面试，再对照原始问答做出录用决定。运营人员负责审核企业、维护搜索词典，追踪 AI 服务的表现。

前端用 **Vue 3** 构建，**Spring Boot** 微服务管理职位、投递和面试记录，**FastAPI + LangGraph** 编排七个 AI 智能体。它们协助撰写职位描述、理解搜索意图、诊断简历、分析人岗匹配、开展多轮面试、回答招聘问题和预测招聘进度。接入阿里云百炼后可以体验真实模型，也可以先用内置规则在本地跑通流程。

[界面实拍](#界面实拍) · [试一轮招聘](#试一轮招聘) · [本地启动](#本地启动) · [系统设计](docs/architecture.md) · [联调脚本](scripts/e2e-verify.py)

## 界面实拍

以下截图来自本地运行的职遇，使用演示账号和示例数据。点击图片可查看大图。

### 求职端 · 从一次搜索开始

> “我在北京做了三年 Java，想转 AI 应用开发，月薪希望在 25K 以上。”

搜索框下方列出了识别到的城市、薪资和技能。想看看其他城市的机会，点掉「北京」就能调整范围。

![求职端自然语言搜索，展示北京、25K 以上和 Java 三个筛选条件及推荐职位](docs/screenshots/search.png)

### 招聘端 · 发布前，先看看求职者会读到什么

填好岗位方向、技能和薪资，AI 就能起草职责与要求。左边修改文案，右边同步预览职位详情。

![招聘端职位编辑器，左侧为 AI 起草的岗位描述，右侧为求职者看到的详情](docs/screenshots/job-editor.png)

### 管理端 · 看看浏览之后有多少人投递

把职位浏览量和简历投递量放在一起看，再沿着招聘漏斗查看初筛和面试进度。右侧列出待办事项和最近的审核记录。

![管理端数据概览，展示平台运营趋势、招聘转化漏斗和审核动态](docs/screenshots/operations.png)

## 试一轮招聘

三个入口可以同时打开。本地演示账号的密码均为 `123456`，只用于开发环境。

| 入口 | 账号 | 从这里开始 |
| --- | --- | --- |
| [求职端](http://127.0.0.1:5174) | `cand_demo` | 搜索岗位，打开简历诊断，看看哪些项目经历值得补充细节 |
| [招聘端](http://127.0.0.1:5173) | `hr_demo` | 从几个关键词起草职位，查看投递，邀请候选人参加面试 |
| [管理端](http://127.0.0.1:5175) | `admin` | 维护技能同义词，核对模型调用、耗时和降级记录 |

试着在面试里只回答一句“做过 AI 项目”，看看面试官如何追问。再补充你做了什么、为什么这么选、结果如何。招聘团队可以对照原始回答复核评分，录用决定由人来做。

## 本地启动

准备 JDK 21、Maven、Python 3.11+、uv、Node.js 20+、npm 和 Docker Compose。以下命令在仓库根目录运行。

```bash
python3 scripts/init-env.py
docker compose --env-file .env -f deploy/docker-compose.yml up -d --wait mysql redis
make ai-install front-install java-build
bash scripts/start-all.sh
bash scripts/start-frontends.sh
```

初始化脚本生成本机专用的数据库密码、JWT 密钥和回调令牌，已有的 `.env` 会保留。首次启动 MySQL 会导入[演示数据](deploy/mysql/init)。复用旧数据卷时，请沿用该实例的数据库密码。

本地脚本默认只监听 `127.0.0.1`，网关在 `8080`，AI 服务在 `8200`。启动日志在 `.runtime-logs/`。运行 `bash scripts/stop-all.sh` 停止应用，运行 `make infra-down` 停止中间件。启动时 Java 服务使用独立的 JAR 副本，重新打包后需重启应用加载新代码。

### 使用百炼

在启动终端导出 `DASHSCOPE_API_KEY` 或在根目录 `.env` 配置该变量，保持 `AI_FORCE_FALLBACK=false` 并重启应用。默认对话模型为 [百炼 DeepSeek](https://help.aliyun.com/zh/model-studio/deepseek-api) 的 `deepseek-v4.1-flash-1214`，向量模型为 `text-embedding-v3`。如果同时填写了 `LLM_API_KEY`，对话服务优先使用它。密钥不应写入前端或提交到 Git。

启用真实模型会把相应任务所需的内容发给百炼，例如搜索词、简历、职位描述或面试回答。可先在求职端搜索“我想在南京找工作”，再到[管理端智能体监控](http://127.0.0.1:5175/#/ai-monitor)查看最近响应模型、Token 用量、向量请求和降级次数。健康接口中的 `llmConfigured` 仅表示已配置。没有密钥时仍可体验本地规则模式。

```bash
make verify
ai-service/.venv/bin/python scripts/e2e-verify.py --bailian
```

第二条命令会通过三个前端代理走完一次招聘流程，更新演示企业和词典，写入新建的 `TEST-ONLY` 测试简历、职位、投递、面试及 Offer。它会向百炼发送合成样本并消耗额度，请只在演示库执行。脚本检查每一步的引擎、面试回调、响应模型和用量增量，遇到降级、错误或漏调即失败。运行期间请避免并发操作。独立部署在其他本机端口时可加 `--port-offset 10000`，对应三个端口 `15173–15175`。

简历中心保存通用诊断。职位详情中的“针对此岗位优化简历”将要求和技能发给模型，结果仅保存在该会话。浏览器按账号保存求职会话、收藏、招聘草稿和备注。旧版本未标注归属的本地数据保留在原位置，不会自动载入当前账号。

### 在临时数据库复测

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

测试端口为 `13306`、`16379`、`15173–15175`、`18080–18081`、`18200` 和 `28101–28109`。Kafka 另用 `19092`，Nacos 另用 `18848` 和 `19848`。测试服务日志保存在 `.runtime-logs/regression/`。详见[联调记录](docs/integration-check.md)。

招聘会服务首次启动会在 `recruit_jobfair` 库中[补建两张附表](backend-java/recruit-jobfair-service/src/main/resources/jobfair-policy.sql)，保存场地、报名名额、截止时间和参展审核状态。旧报名保留原展位，缺少审核记录的报名按已通过处理。待审核的企业占用名额，驳回后释放名额，通过后分配展位。

## 顺着一次投递读代码

1. [Vue 三端](frontend) 通过网关提交请求，工作台由 [BFF](backend-java/recruit-bff) 聚合数据。
2. [投递服务](backend-java/recruit-application-service) 校验重复提交和状态流转，调用 [人岗匹配](ai-service/app/agents/matching_agent.py) 分析简历与岗位的差距。
3. [面试服务](backend-java/recruit-interview-service) 保存每轮问答，[面试智能体](ai-service/app/agents/interview_agent.py) 处理追问与评估。
4. [模型适配层](ai-service/app/core/llm_factory.py) 校验结构化输出。模型不可用时，[规则引擎](ai-service/app/fallback/engine.py) 接手，管理端可以看到降级次数。
