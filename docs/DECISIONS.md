# DECISIONS — CodeGuard-Agent 架构决策日志（ADR）

> 记录每个关键架构选型、否定方案与后续计划调整的原因。  
> **双重用途**：① 跨工作区同步回春招简历与面经库的唯一变更真源；② 面试被问“为什么用 A 不用 B”的现成弹药库。

---

## ADR-001：代码检索采用 Git Diff + 文件树 + 按行切片，放弃向量库（pgvector）
- **状态**：已确认（2026-12-18）
- **背景**：最初考虑给代码库做 Embedding 存入 `pgvector` 做语义召回。
- **决策**：砍掉向量库，改用 `Git Diff + 仓库文件树 + 关键词检索 + 按行切片按需读码`。
- **理由**：
  1. 代码审查的核心诉求是**精确符号定位、调用方/定义跳转和准确行号**，向量相似度召回容易拉回“长得很像但不是真实调用链”的噪音，反而增加误报；
  2. 每次 PR 新 Commit 都要增量重建代码向量索引，工程维护重且收益低，属于典型“为了简历堆技术词”的伪需求；
  3. 行业主流 Coding Agent（Claude Code / Codex）同样以结构化工具按需读文件为主，配合 Skill 渐进披露更贴近一线实践。
- **影响**：无需部署 PostgreSQL/pgvector，技术栈聚焦 MySQL + Redis + Kafka + Docker，简历逻辑更干净。

## ADR-002：默认大模型采用 DeepSeek，通过 Spring AI OpenAI 兼容协议接入
- **状态**：已确认（2026-12-18）
- **背景**：项目需频繁调试多阶段 Agent 循环并在 Day 15 跑 30 PR 离线评测，需要高性价比且原生支持 Tool Calling / JSON 输出的模型，同时在 Day 14 保留限流降级切备用模型的能力。
- **决策**：默认采用 **DeepSeek**（`deepseek-chat`），在 Spring AI 1.0/1.1 中优先采用 OpenAI 兼容 Starter（`spring-ai-starter-model-openai`，`base-url: https://api.deepseek.com`，显式关闭 `embedding.enabled=false`），必要时也可评估原生 `spring-ai-starter-model-deepseek`。
- **理由**：DeepSeek 性价比高、代码理解强；走 OpenAI 兼容协议后续切换通义千问 / OpenAI / 其他兼容备用模型只需改配置，无需重写 SDK 适配层。
- **风险与注意**：DeepSeek 不提供同端点 Embedding 接口，因此必须显式关闭自动装配的 Embedding 端点（本项目已由 ADR-001 确认无需 Embedding）。

## ADR-003：采用“四层洋葱”渐进构建，严禁 Layer 1 提前引入中间件
- **状态**：已确认（2026-12-18）
- **决策**：严格按 `Layer 1 MVP → Layer 2 Agent/Context/Skill → Layer 3 Harness 沙箱/Checkpoint → Layer 4 Kafka/Redisson/Lua 限流/评测` 顺序逐层包裹。
- **理由**：
  1. 先跑通 Day 4 单轮基线（Baseline），Day 15 才能拿到真实、可复现的“单轮 vs 多阶段”误报率与召回率对比数据；
  2. 避免前期陷入 Kafka/Docker/Redis 环境联调泥潭而迟迟跑不出第一次真实 PR Review；
  3. 每加一层都有明确的前一层痛点作为动机（如同步审查超 10s → 引出 Kafka；单轮瞎编行号 → 引出 Verifier）。

## ADR-004：本地 Webhook 调试采用“真签名回放脚本为主 + smee.io 按需演示”
- **状态**：已确认（2026-12-18）
- **背景**：GitHub 无法直接回调本机 `localhost`。
- **决策**：日常开发与 30 PR 离线评测使用本地脚本按真实 GitHub `X-Hub-Signature-256` 规则生成 HMAC-SHA256 签名并直打本地接口；仅在真实仓库演示或录屏时接入 `smee.io` 转发。
- **理由**：日常开发零公网延迟、可 100% 复现任意历史公开 Bug PR，且验签代码路径与真实生产完全一致（不走“测试模式绕过验签”的后门）。

## ADR-005：在核心链路中刻意落地自定义线程池与全链路可观测性
- **状态**：已确认（2026-12-18）
- **决策**：① 在 Day 7 Analyzer 并行只读子任务中手写配置合理的 `ThreadPoolExecutor` + `CompletableFuture`（并透传 MDC 上下文）；② 在 Day 14 落地 `MDC TraceID` 透传与 Micrometer 关键指标。
- **理由**：既是 Agent 多路并行提速与排查慢审查/Token 飙升的真实工程刚需，也直接补齐真实 Java 后端并发与线上可观测性的项目实战载体。

## ADR-006：Layer 1 即固定三处策略接口边界，避免逐层叠加返工
- **状态**：已确认（2026-12-18）
- **决策**：从 Layer 1 起抽清 `ReviewTaskDispatcher`（L1 同步直调 → L4 切 Kafka Producer）、`ReviewEngine`（`single-pass` 基线 vs L2 `multi-stage` 引擎，配置切换）与 `ReviewPublisher`（`dry-run` vs `github-comment`）。
- **理由**：隔离各层演进变化点，且保证 Day 15 离线评测能在同一代码库内无损跑 Baseline vs Multi-Stage A/B 对比。

## ADR-007：Day 5 按需读码采用“本地浅克隆隔离工作区”，而非 GitHub Code Search API
- **状态**：已确认（2026-12-18）
- **决策**：Day 3 拉 PR 变更列表走 GitHub REST API；Day 5 抽象 `RepoWorkspace`，落地本地临时目录浅克隆 + `checkout head_sha` 支撑文件树、关键词搜索与按行切片，并在 Day 10 直接供 Docker 沙箱只读挂载复用。
- **理由**：GitHub Code Search API 仅索引默认分支、无法检索 PR 未合并的 `head_sha` 且限流极严；本地浅克隆一次建设同时服务 Layer 2 读码与 Layer 3 沙箱。

## ADR-008：Day 11 建表一步到位兼容 Day 13 Commit 状态机
- **状态**：已确认（2026-12-18）
- **决策**：Day 11 拆分为 `review_task`（含 `(repo, pr_number, commit_sha)`、状态机与 `SUPERSEDED` 关联）与 `review_checkpoint`（按 `task_id + stage` 存快照与外部副作用幂等标记）两张核心表。
- **理由**：避免 Day 13 引入 Redisson 锁与状态机时二次改表和重写 DAO。

## ADR-009：Day 14 Redis Lua QPM/TPM 限流下沉至 LLM 调用网关 / Advisor 层
- **状态**：已确认（2026-12-18）
- **决策**：QPM/TPM 双维度令牌桶（请求前预估预扣 + 响应后按真实 `Usage` 修正差额）、Token 预算熔断、备用模型降级与 Micrometer 统计统一收口在 LLM 调用切面，而非仅拦在 Webhook 入口。
- **理由**：多阶段 Agent 单次任务会并发触发多次 LLM 请求，下沉到模型调用层才能真正防止内部并行打爆配额。
