# STATUS.md — CodeGuard-Agent

> 更新于 2026-12-18｜覆写维护，严格 ≤ 40 行

## 当前阶段
- **阶段**：Day 3 收口完成，进入 **Day 4（Layer 1 单轮 LLM Review）详细设计**。
- **Day 3 已完成**：
  - Maven 工程（Java 21 + Spring Boot `3.5.16`，Spring AI BOM `1.1.8` 占位），`mvn test` 全绿（10 用例）。
  - `WebhookSignatureVerifier`（HMAC-SHA256 + 常量时间比对）与 `GithubWebhookController`（401 / 200 忽略 / 202 接收）。
  - `GithubDiffClient` + `DiffFilter`（锁文件/二进制/超长 Patch 过滤与截断）+ `LoggingReviewTaskDispatcher`。
  - `scripts/replay-webhook.ps1` 真实签名回放已验真：命中 `spring-projects/spring-petclinic#2766`，202 Accepted，打印 3 个清洗后文件（+44/-8）。
  - 口头抽考未通过 → 已改为由我讲清考点（不卡进度）。

## 已确认基础约定
- **核心技术栈**：Java 21 + Spring Boot 3 + Spring AI（正式版）+ MySQL + Redis + Kafka + Docker。
- **默认大模型**：DeepSeek（`deepseek-chat`，OpenAI 兼容接口，环境变量 `DEEPSEEK_API_KEY`）。
- **构建节奏**：4 层洋葱逐层交付（MVP → Context/Skill/Workflow → Harness/沙箱/Checkpoint → Kafka/Redisson/限流/评测）；Layer 1 不提前引入中间件。

## 下一步（新窗口第一轮动作）
1. 输出 **Day 4 详细设计**（Spring AI 接 DeepSeek、`ReviewFinding` Schema、单轮 Baseline Review、PR Comment 回写 + Dry-Run 模式），等用户确认后再写代码。
2. 确认 `pom.xml` 加入 `spring-ai-starter-model-openai` 时关闭 embedding 自动装配（DeepSeek 无 embedding 端点）。
