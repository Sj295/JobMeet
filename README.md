![职遇 JobMeet · 从一句话找工作，到下一次见面](docs/cover.svg)

**职遇 JobMeet** 是一款 AI 招聘平台。求职者可以跟踪每次投递，招聘团队可以对照简历和面试原文评估候选人，运营人员可以查看从职位浏览到入职的转化情况。

<p align="center">
  <a href="docs/features.md#求职者">求职端</a>　·　<a href="docs/features.md#招聘团队">招聘端</a>　·　<a href="docs/features.md#平台运营">管理端</a>　·　<a href="docs/getting-started.md"><strong>本地体验</strong></a>
</p>

## 一句话找工作

示例中的求职者林知远想在北京做 Java 微服务开发，期望月薪 25K。他把需求告诉求职助手，得到两张职位卡片。在对话里就能查看详情、收藏职位或投递简历。

![求职助手根据北京、Java 和期望月薪 25K 推荐两个在招职位](docs/screenshots/search.png)

## 一次投递，两份报告

林知远投递了第一个岗位。匹配报告列出了他的 Java、Kafka 和 Redis 经验，也标出了需要核实的 Nacos 和 MySQL 技能。面试中，AI 面试官进一步追问，如果流量涨到五倍，他会怎样保证系统稳定运行？

| 人岗匹配 · 88.5 分 | 面试表现 · 84 分 |
| :---: | :---: |
| ![匹配报告列出 Java、Kafka 等已命中技能，以及 Nacos 和 MySQL 两项待核实技能](docs/screenshots/match.png) | ![面试报告分别展示技术深度、架构设计、沟通表达和问题解决得分](docs/screenshots/interview.png) |
| [对照简历原文](docs/features.md#简历筛选) | [回看三轮问答](docs/features.md#面试实录) |

## 收到 Offer

招聘团队复核三轮问答后，向林知远发出 **30K × 15 薪** 的 Offer。他可以在个人中心核对入职日期、回顾投递进度，再选择接受或婉拒。

![待确认的 Offer 和同一职位从投递、初筛、面试评估到发放 Offer 的进度](docs/screenshots/offer.png)

## 招聘转化看板

在这组演示数据中，招聘团队收到 **4 份投递**，安排了 **3 场面试**，发出 **2 份 Offer**，已有 **1 人**确认入职。运营人员可以在同一页查看各阶段转化率、待审核企业和即将开始的招聘会。

![运营工作台展示浏览与投递趋势、各阶段转化率、待办事项和最近动态](docs/screenshots/operations.png)

以上截图使用项目内置的虚构人物、企业和岗位。更多场景见[简历诊断](docs/features.md#简历诊断)、[职位起草](docs/features.md#职位起草)、[候选人看板](docs/features.md#候选人看板)和[专场招聘会](docs/features.md#专场招聘会)。
