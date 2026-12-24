# STATUS.md — CodeGuard-Agent

> 更新于 2026-12-24｜覆写维护，严格 ≤ 40 行

## 当前阶段
- **阶段**：**Day 5（按需读码 Tool 集）已完成并验真**，待推送首个 GitHub 里程碑提交 & 进入 **Day 6（Skill 渐进披露 + 超长工具输出压缩）**。
- **已完成**：
  - Layer 1（Day 3 – Day 4）：Maven 工程、HMAC-SHA256 常量时间验签、GitHub Diff 拉取与过滤、DeepSeek 单轮基线引擎（`spring.ai.model.embedding=none`）、Dry-Run/GitHub 回写策略。
  - Day 5：`WorkspacePathGuard` 路径穿越电子围栏、`RepoWorkspace` / `LocalRepoWorkspace`、`GitWorkspaceManager` 浅克隆与自动清理、`ReadonlyCodeTools`（`listFiles`/`searchCode`/`readFileLines` 三工具）；`mvn test` 23/23 全绿。
- **尚未开始**：关联 GitHub 远程仓库并首推；Day 6（Skill 渐进披露 + 超长输出压缩）→ Day 7-8（多阶段工作流与熔断）。

## 已确认协作与技术约定
- **第一 OKR**：用户真正学懂并能扛住面试追问；本项目 `AGENTS.md` 已固定讲解顺序为“**先讲清加了什么零件与完整流程 → 再讲为什么这么设计与翻车坑 → 面试答法**”。

## 环境现状
- `JDK 21.0.11` / `Maven 3.8.8` / `Git` 就绪；尚未配置 `git remote`（待用户在 GitHub 新建空仓库提供 URL 后推送）。

## 下一步
1. 用户提供 GitHub 空仓库地址后，按阶段打干净的 Commit 推送上云；
2. 推进 Day 6 详细设计与实现（Skill 渐进披露加载器 + 超长日志摘要压缩器）。
