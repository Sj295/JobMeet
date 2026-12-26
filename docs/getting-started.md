# 本地体验职遇

[项目首页](../README.md) · [功能图览](features.md) · [开发与测试](development.md)

三端共用一套招聘数据。只需启动 MySQL、Redis 和应用服务，就能使用本地规则体验完整流程。需要体验大模型时，可以再[接入百炼](#接入百炼)。

## 启动应用

准备 JDK 21、Maven、Python 3.11+、uv、Node.js 20+、npm 和 Docker Compose。以下命令均在仓库根目录执行。

首次使用时，运行初始化脚本生成本机的数据库密码、JWT 密钥和回调令牌。已有 `.env` 的环境可跳过此步，复用 MySQL 数据卷时请沿用该实例的密码。

```bash
python3 scripts/init-env.py
```

启动中间件，然后安装依赖、打包并运行应用。

```bash
docker compose --env-file .env -f deploy/docker-compose.yml up -d --wait mysql redis
make ai-install front-install java-build
bash scripts/start-all.sh
bash scripts/start-frontends.sh
```

MySQL 首次初始化时会导入[演示数据](../deploy/mysql/init)。启动脚本默认监听 `127.0.0.1`，网关使用 `8080`，AI 服务使用 `8200`。各服务日志保存在 `.runtime-logs/`。

## 切换三个工作台

在浏览器中分别打开下列入口。表中账号来自演示库，共用本地演示密码 `123456`。

| 工作台 | 演示账号 | 先看这里 |
| --- | --- | --- |
| [求职端](http://127.0.0.1:5174) | `cand_demo` | 在「个人求职中心」查看投递进度、面试反馈和待确认的 Offer |
| [招聘端](http://127.0.0.1:5173) | `hr_demo` | 在「面试与 Offer」中找到高级 Java 微服务开发工程师，打开「查看报告与问答实录」 |
| [管理端](http://127.0.0.1:5175) | `admin` | 在「数据概览」切换浏览与投递、面试转化和智能调用视图 |

## 跑一轮新的招聘

1. 在招聘端进入「发布职位」，填入示例后改成容易辨认的职位名称。生成 JD，核对预览并发布。
2. 在求职端搜索新职位，选择已保存的简历并投递。也可以先点「针对此岗位优化简历」，查看这份简历与职位要求的差距。
3. 刷新招聘端的候选人看板，打开刚刚收到的投递，核对匹配依据后发起面试邀约。
4. 在求职端的「面试日程与 AI 面试室」选择邀约并开始面试。试着先回答“做过 AI 项目”，再根据追问补充个人职责、技术选择和可量化的结果。
5. 招聘方复核报告与原始回答，决定是否发出 Offer。求职者可以核对薪酬、入职日期，选择接受或婉拒。

简历中心保存通用诊断。岗位专属建议仅保存在对应会话中。浏览器按账号隔离求职会话、收藏、招聘草稿和备注，旧版未标注归属的本地记录不会自动载入新账号。

## 接入百炼

在启动终端导出 `DASHSCOPE_API_KEY`，或在根目录 `.env` 配置该变量。保持 `AI_FORCE_FALLBACK=false`。如果应用已经运行，先停止再重新启动应用与前端。

```bash
bash scripts/stop-all.sh
bash scripts/start-all.sh
bash scripts/start-frontends.sh
```

默认对话模型是[阿里云百炼 DeepSeek](https://help.aliyun.com/zh/model-studio/deepseek-api) 的 `deepseek-v4.1-flash-1214`，向量模型为 `text-embedding-v3`。若同时配置 `LLM_API_KEY`，对话服务优先使用它。其他选项见[配置示例](../.env.example)。

启用真实模型会消耗额度，并把任务涉及的搜索词、职位描述、简历或面试回答发给百炼。体验时请使用虚构材料。可以搜索“我想在南京找工作”，再到[智能体监控](http://127.0.0.1:5175/#/ai-monitor)核对最近响应模型、Token 用量、向量请求和降级计数。`llmConfigured` 仅表示模型已配置。

## 停止服务

```bash
bash scripts/stop-all.sh
make infra-down
```

第一条命令停止应用，第二条停止此项目通过 Compose 启动的中间件。
