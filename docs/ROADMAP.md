# ROADMAP — CodeGuard-Agent 四层洋葱演进路线图

> **执行节奏**：按每天 ~70 分钟（时段 A）拆分为 **Day 3 – Day 15（共 13 个开发日）**；时间充裕时可合并推进。  
> **演进约定**：本路线图是活文档。开发中如发现更合理的模块边界或技术方案，允许随时调整，但须同步记录到 `docs/DECISIONS.md` 并评估是否影响 `docs/PRD.md` 的简历卖点。

---

## 第一圈：Layer 1 — 最小可跑闭环 MVP（Day 3 – Day 4）
> **圈层目标**：不碰中间件、不碰沙箱，先把“收 Webhook → 拉真实 PR Diff → 调一次 DeepSeek 输出结构化 Review”端到端跑通，同时产出一个**单轮基线（Baseline）**，供 Day 15 做离线评测对比！

- [x] **Day 3｜工程初始化 + Webhook 验签 + GitHub Diff 拉取**
  - **交付**：Maven 工程（Java 21 + Spring Boot 3 + Spring AI）、`WebhookSignatureVerifier`（HMAC-SHA256 常量时间比对）、`GithubWebhookController`、`GithubDiffClient`（拉公开 PR `/pulls/{n}/files` 并过滤锁文件/二进制）、本地 PowerShell 签名回放脚本。
  - **严禁提前做**：不引入 MySQL/Redis/Kafka Java 依赖、不写 LLM 调用、不写 Docker 沙箱。
  - **验收**：运行回放脚本命中真实 GitHub 开源 PR，控制台打印清洗后的结构化 Diff；单测覆盖验签成功/失败/篡改场景。
- [ ] **Day 4｜Spring AI 接入 DeepSeek + 单轮基线 Review & 回写接口**
  - **交付**：接入 DeepSeek（`deepseek-chat`）、定义结构化 `ReviewFinding` Schema、完成单轮 Baseline Review 服务与 GitHub PR Comment 回写客户端（支持 Dry-Run 本地打印模式防污染开源仓库）。
  - **验收**：对 1 个真实开源 Bug PR 跑通端到端 Review，输出合法 JSON 结果并留存 Baseline 耗时与 Token 统计。

---

## 第二圈：Layer 2 — Context 工程、Skill 渐进披露与多阶段工作流（Day 5 – Day 8）
> **圈层目标**：从“傻瓜单轮 Prompt”升级为**真正懂代码库上下文、懂团队规范、能自我核验纠错的 Agent 引擎**。

- [ ] **Day 5｜按需读码 Tool 集（Diff + 仓库文件树 + 按行切片 + 关键词搜索）**
  - **交付**：封装受控只读代码工具（GitHub API 或本地浅克隆工作区模式——设计阶段拍板），强制路径合法性校验与单次行数上限。
  - **验收**：Agent 能针对一个跨文件调用的 PR，自主调用工具按行拉取被调用函数定义后再给出结论。
- [ ] **Day 6｜Skill 渐进披露加载器 + 超长工具输出压缩**
  - **交付**：沉淀 3~5 份审查 Skill（如 Java 并发/事务、SQL/索引、安全/注入、异常处理），实现“元信息索引常驻 → 按语言/Diff 特征按需加载正文”机制；实现超长工具输出头尾保留+堆栈摘要压缩器。
  - **验收**：验证未命中 Skill 时不消耗正文 Token，命中时精准加载；超长日志压缩后 Token 显著下降且保留关键异常栈。
- [ ] **Day 7｜Planner-Analyzer-Verifier 多阶段工作流 + 自定义线程池**
  - **交付**：拆分三阶段编排——Planner 按影响面拆子任务 → Analyzer 用**自定义 `ThreadPoolExecutor` + `CompletableFuture`** 并行只读分析 → Verifier 核验每条缺陷是否绑定真实存在的文件路径与行号区间。
  - **验收**：构造“模型瞎编行号/文件名”的测试用例，Verifier 能拦截并标记未通过。
- [ ] **Day 8｜定向补证重执行 + 步数/Token 预算熔断**
  - **交付**：Verifier 未过核验时触发定向补证循环（带回缺口提示），增加最大循环步数、单任务 Token 预算上限与降级收口机制，彻底防死循环烧钱。
  - **验收**：单测验证正常补证收敛与超预算强制熔断收口两条路径。

---

## 第三圈：Layer 3 — Harness 工程护栏：Hooks + Docker 沙箱 + Checkpoint（Day 9 – Day 11）
> **圈层目标**：给 Agent 戴上生产级“安全缰绳”，让它能动真格跑编译/单测/Patch 验证，同时出事可拦、崩溃可续。

- [ ] **Day 9｜Harness Hooks 工具权限门禁**
  - **交付**：在 Tool 调用统一入口插入 `PreToolUse` / `PostToolUse` Hook 链：只读工具直接放行并审计；命令执行/Patch 验证类工具经白名单/危险命令规则拦截，强制路由至沙箱执行器。
  - **验收**：单测验证危险命令（如外连网络、越权读宿主机路径）被 Hook 直接阻断并记录审计日志。
- [ ] **Day 10｜Docker 沙箱执行器（资源配额 + 禁外网 + 超时强杀）**
  - **交付**：启动 Docker Desktop，封装容器化执行器（`--network=none`、CPU/内存上限、只读挂载源码/临时工作目录、进程超时强制 `kill` + 自动清理容器），在沙箱内执行指定单测或 Patch 校验。
  - **验收**：验证合法单测返回真实退出码与截断日志；验证死循环/联网脚本在沙箱内被超时强杀或阻断，宿主机无残留容器。
- [ ] **Day 11｜MySQL Checkpoint 状态持久化与断点续跑**
  - **交付**：启动 `docker-compose.yml` 中的 MySQL，建任务/节点轨迹表，在每个关键 Stage（Planned / Analyzed / Verified / Published）落盘 Checkpoint；支持任务中断后按 `taskId` 从最近成功节点恢复，且跳过已执行的外部副作用动作（如已发表的 PR 评论）。
  - **验收**：模拟 Analyzer 完成后强杀进程，重启恢复时跳过 Planner/Analyzer 直接从 Verifier 续跑完结。

---

## 第四圈：Layer 4 — 生产高可用架构 + 可观测性 + 30 PR 离线评测（Day 12 – Day 15）
> **圈层目标**：补齐高并发后端护城河、全链路可观测性与硬核量化证据，完成开源收口。

- [ ] **Day 12｜Kafka 异步解耦 Webhook 受理 + 手动 Commit & 死信重试**
  - **交付**：启动 Kafka，Webhook 入口验签后仅落初始记录并投递 Kafka 立即返回 202（<100ms 彻底避开 GitHub 10s 超时）；消费端手动 ack offset + 分类异常（可重试 vs 不可重试）+ 死信 Topic 兜底。
  - **验收**：模拟消费异常验证重试与死信流转，验证 Webhook 端响应延迟稳定在百毫秒内。
- [ ] **Day 13｜Redisson 分布式锁 + `(repo, pr_id, commit_sha)` 状态机幂等**
  - **交付**：启动 Redis，引入 Redisson 锁与 PR Commit 状态机（`PENDING → RUNNING → SUCCEEDED / FAILED / SUPERSEDED`），解决同一 Commit 重复投递与同一 PR 连续 Push 新 Commit 的并发重入/旧任务废止问题。
  - **验收**：并发重放 5 次同一 Webhook 与连续 Push 2 个 Commit，验证仅有效执行 1 次且无重复评论。
- [ ] **Day 14｜Redis + Lua QPM/TPM 双维度令牌桶限流 + MDC TraceID & Micrometer**
  - **交付**：用原子 Lua 脚本实现 QPM（请求数）+ TPM（Token 预估预扣与返回差额修正）双维度令牌桶 + 指数退避/备用模型降级；全链路打通 `MDC TraceID`（HTTP → Kafka Header → 线程池装饰器 → 日志）与 Micrometer 指标（阶段耗时、Token 消耗、限流/拦截计数）。
  - **验收**：压测触发 QPM/TPM 阈值验证准确限流与退避；一条 PR 审查日志可用同一个 `TraceID` 串起完整链路。
- [ ] **Day 15｜30 个开源真实 Bug PR 离线评测 + README 开源收口**
  - **交付**：收集 30 个带真实已知缺陷的公开 PR，用同一批样本对比 **Day 4 单轮基线** vs **完整 `CodeGuard-Agent`**，输出真实召回率、误报率、平均耗时与 Token 成本报告；补齐 `README.md` 架构图与运行指南，推送 GitHub，并同步实测数字回春招简历！
