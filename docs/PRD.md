# PRD — CodeGuard-Agent（GitHub PR 深度审查与沙箱验证 Agent）

> **定位**：面向 GitHub PR 的自动化深度代码审查与受控沙箱验证 Agent 平台。  
> **双重目标**：① 做成一个可真实跑在开源仓库 PR 上、可量化评测的干净开源工程；② 每一块核心实现都能扛住 Java 后端 + AI Agent 工程岗 3 轮连环深挖。

---

## 1. 解决什么真实痛点（为什么不是“把 Diff 扔给大模型”）

单轮直接把 Git Diff 塞进 Prompt 做 Code Review 有四个致命缺陷：
1. **跨文件幻觉高**：只看局部 Diff 缺少调用方、类型定义和业务不变量，模型经常误报或瞎编行号。
2. **上下文失控**：大 PR 动辄夹带锁文件/生成代码，把所有审查规范硬塞 System Prompt 又会导致注意力稀释和 Token 暴涨。
3. **只说不验**：模型嘴上说“有 Bug / 这样改能修”，但不跑单测和编译，没有确定性验证闭环，也缺乏执行安全隔离。
4. **缺生产级工程护栏**：Webhook 10s 超时重投、同一 PR 连续 Push 并发重入、多任务并发打爆 LLM 的 QPM/TPM 配额、以及中途失败从头重跑浪费成本。

---

## 2. 核心需求与简历卖点映射（可演进，改动作须记入 `DECISIONS.md`）

| 模块编号 | 核心能力 | 对应简历卖点 | 必须埋入的真实后端考点 |
|---|---|---|---|
| **M1** | **Planner-Analyzer-Verifier 多阶段工作流** | 按变更影响面拆解子任务，强制缺陷绑定真实文件与行号证据，未过核验触发定向补证重执行，降低跨文件审查幻觉 | **自定义 Java `ThreadPoolExecutor` + `CompletableFuture`** 并行执行只读子分析任务（显式配核心/最大线程数、有界队列、命名线程工厂与拒绝策略，拒绝无脑 `Executors`） |
| **M2** | **Context 工程 + Skill 渐进披露 + 输出压缩** | Git Diff + 仓库文件树 + 关键词按行切片按需读码；审查规范沉淀为 Skill 渐进加载；超长工具输出摘要压缩控 Token | 受控只读 Tool 协议、文件/路径穿越防护、Skill 元数据路由 + 冲突治理 |
| **M3** | **Harness Hooks 门禁 + Docker 沙箱 + Checkpoint** | Hooks 工具权限拦截（只读放行、执行路由进沙箱）；Docker 隔离跑单测/Patch 验证并设资源与超时熔断；MySQL Checkpoint 断点续跑与回放 | 容器安全隔离（`--network=none`、内存/CPU 配额、只读挂载、超时强杀）、状态机快照与非幂等动作防重放 |
| **M4** | **Kafka 异步解耦 + Redisson + PR Commit 状态机** | Kafka 解耦 Webhook 受理与长耗时审查；Redisson 分布式锁 + `(repo, pr_id, commit_sha)` 状态机防重入与消费幂等 | Webhook 验签防伪造、手动提交 offset 时机、死信重试、连续 Push 取消/跳过旧 Commit |
| **M5** | **Redis Lua 双维度限流 + 可观测性 + 离线评测** | Redis + Lua 令牌桶管住 QPM/TPM 双维度限流与指数退避降级；30 个真实开源 Bug PR 离线评测集对比单轮基线 | **MDC `TraceID` 全链路透传 + Micrometer/Actuator 指标**（记录每阶段耗时、Token 消耗、拦截与重试次数）；真实量化指标替换简历占位值 |

---

## 3. 明确的非目标（刻意不做，防范围蔓延与找雷）

- **不引入向量数据库（如 `pgvector` / Milvus）**：代码审查强依赖精确符号、文件结构与行号，向量语义检索容易召回相似但无关代码且维护重（见 `ADR-001`）。
- **不做复杂前端大屏**：优先交付清晰的 REST API、GitHub PR Comment 渲染、CLI/回放脚本与结构化评测报告；需要演示图时用 Markdown/Actuator 指标输出即可。
- **不把多租户计费、OAuth 商业化后台混进核心链路**：聚焦单/多仓库 Webhook 接入与核心 Agent/Harness 深度。

---

## 4. 模块完成验收标准（对齐真实面试必考追问树 `P-CG1`–`P-CG5`）

每个模块写完，必须同时满足 **“代码跑通测试”** + **“用户能脱稿答出以下追问”** 才算 Done：

- **`P-CG1`（对应 M1）**：为什么不单轮直接扔 Diff、多阶段多花的延迟/Token 值不值？Planner 按什么维度拆子任务？Verifier 怎么核验文件与行号不是模型瞎编的？定向补证怎么防死循环（最大步数/Token 预算熔断）？并行子任务线程池参数与防打满怎么配？
- **`P-CG2`（对应 M2）**：为什么不用向量库而用 Diff + 文件树 + 按行切片？跨文件调用链漏读怎么办？审查规范为什么做成 Skill 渐进披露而不是全塞 System Prompt（元信息路由 → 按需加载 → 误触发与冲突治理）？MCP 和 Skill 的本质区别是什么？几千行单测报错日志怎么压缩不丢关键堆栈？
- **`P-CG3`（对应 M3）**：Harness Hooks 拦在工具调用的哪个切点、怎么区分只读与执行类工具？Docker 沙箱怎么防恶意 PR 代码越权（禁外网/CPU 内存配额/超时强杀/只读挂载）？MySQL Checkpoint 存哪些字段、崩溃续跑怎么避免重复发 PR Comment？
- **`P-CG4`（对应 M4）**：Webhook 验签怎么防伪造和时序攻击？为什么要异步解耦（GitHub 10s 超时重试）？同一 PR 短时间连推 3 个 Commit，Redisson 锁和状态机怎么防重入、旧 Commit 要不要停？Kafka 消费失败怎么重试、何时进死信、手动 commit offset 放在哪一步？
- **`P-CG5`（对应 M5）**：为什么普通固定窗口限流不行、Redis Lua 令牌桶怎么同时管住 QPM 和 TPM（调用前预估还是返回后补扣差额）？触发限流后排队、指数退避还是切备用模型？怎么靠 `TraceID` 日志和 Micrometer 定位单次审查慢在哪？30 个开源 Bug PR 评测集怎么挑、真召回/误报怎么定义、怎么防过拟合？
