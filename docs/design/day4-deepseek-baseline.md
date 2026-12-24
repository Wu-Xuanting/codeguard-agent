# Day 4 详细设计：Spring AI 接入 DeepSeek + 单轮基线 Review & 回写接口

> **对应阶段**：Layer 1（最小可跑闭环 MVP）第 2 步  
> **前置决策**：遵循 `ADR-002`、`ADR-003`、`ADR-006`

---

## 1. 需求对齐与边界

### 本步目标
1. 引入 `spring-ai-starter-model-openai`，通过 OpenAI 兼容协议接入 DeepSeek（`deepseek-chat`），显式关闭 `spring.ai.openai.embedding.enabled=false`。
2. 落地 `ReviewEngine` 策略接口及其 Layer 1 实现 `SinglePassReviewEngine`（即 Day 15 离线评测的 **Baseline 基线**），输出强类型结构化 `ReviewResult`（含 `ReviewFinding` 列表、耗时与真实 Token 消耗）。
3. 落地 `ReviewPublisher` 策略接口及其双实现：`DryRunReviewPublisher`（默认，本地渲染 Markdown 报告，防污染开源仓库）与 `GithubCommentReviewPublisher`（真实回写 PR Comment）。
4. 升级 `ReviewTaskDispatcher` 默认实现为 `SyncReviewTaskDispatcher`：串起 `拉取过滤 Diff → 单轮 LLM 审查 → 渲染并发布`。

### 对应面试追问点
- **`ADR-002`（模型协议与选型）**：为什么用 OpenAI 兼容 Starter 接 DeepSeek 而不硬编码专有 SDK？为什么必须关掉 Embedding 自动装配？
- **结构化输出可靠性**：如何保证大模型返回稳定的 JSON Schema 而不因自然语言废话或 Markdown 包裹导致反序列化失败？
- **评测基线与安全演习**：为什么 Layer 1 要保留单轮 `ReviewEngine` 实现并做 `Dry-Run` 开关？

### 本步故意不做
- 不做跨文件只读工具（Day 5）、Skill 渐进披露（Day 6）、多阶段编排（Day 7-8）。
- 不引入 MySQL / Redis / Kafka / Docker。

---

## 2. 依赖与配置变更

### `pom.xml` 新增
- `org.springframework.ai:spring-ai-starter-model-openai`（版本由 Day 3 已引入的 `spring-ai-bom:1.1.8` 统一管理）。

### `application.yml` 新增
```yaml
spring:
  ai:
    model:
      chat: openai
      embedding: none
      image: none
      moderation: none
      audio:
        speech: none
        transcription: none
    openai:
      api-key: ${DEEPSEEK_API_KEY:dummy-key-for-tests}
      base-url: ${DEEPSEEK_BASE_URL:https://api.deepseek.com}
      chat:
        options:
          model: ${DEEPSEEK_MODEL:deepseek-chat}
          temperature: 0.1
          response-format:
            type: JSON_OBJECT

codeguard:
  review:
    engine: ${CODEGUARD_ENGINE:single-pass}
    publisher: ${CODEGUARD_PUBLISHER:dry-run}
```

---

## 3. 核心接口与数据结构

```text
src/main/java/com/codeguard/
├── review/
│   ├── ReviewSeverity.java            # CRITICAL / HIGH / MEDIUM / LOW
│   ├── ReviewFinding.java             # file, line, severity, category, title, description, suggestion
│   ├── ReviewMetrics.java             # model, latencyMs, promptTokens, completionTokens, totalTokens
│   ├── ReviewResult.java              # summary, findings, metrics
│   ├── ReviewEngine.java              # 策略接口（L1 single-pass -> L2 multi-stage）
│   ├── SinglePassReviewEngine.java    # Day 4 Baseline 实现（ChatClient + JSON 容错解析 + Usage 统计）
│   ├── ReviewCommentFormatter.java    # 将 ReviewResult 渲染为清晰的 Markdown PR Comment
│   ├── ReviewPublisher.java           # 策略接口（dry-run vs github）
│   ├── DryRunReviewPublisher.java     # 默认实现：本地日志打印完整 Markdown + Token 统计
│   └── GithubCommentReviewPublisher.java # 调用 POST /repos/{owner}/{repo}/issues/{pr}/comments
└── core/
    └── SyncReviewTaskDispatcher.java  # 替换 Day 3 仅打印日志的实现，串起 Diff -> Engine -> Publisher
```

### 关键工程细节
1. **空 Diff 短路**：若 `FilteredPrDiff.keptFiles()` 为空（例如 PR 只改了锁文件或图片），直接跳过 LLM 调用返回空缺陷报告，节省 Token 与延迟。
2. **JSON 容错与严格解析**：即便开启 `response-format: JSON_OBJECT`，仍在解析器中做一次 Markdown Fence（```` ```json ... ``` ````）剥离兜底；若仍解析失败，抛出明确的 `ReviewParseException` 并记录原始响应前 500 字符便于排障。
3. **Token 与耗时基线落日志**：从 Spring AI `ChatResponse.getMetadata().getUsage()` 读取真实 `promptTokens` / `completionTokens` / `totalTokens`，连同 `latencyMs` 一起封装进 `ReviewMetrics`，作为 Day 15 基线对比数据来源。
4. **PR Comment 回写端点**：GitHub PR 在 API 层面属于 Issue，发表顶层总结评论调用 `POST /repos/{owner}/{repo}/issues/{prNumber}/comments`（复用 `githubRestClient`），且在 `GithubCommentReviewPublisher` 中校验 `GITHUB_TOKEN` 非空，未配置时给出明确报错。

---

## 4. 验证与验收标准

1. **单元测试（`mvn test`，零外部 API 费用）**：
   - `SinglePassReviewEngineTest`：Mock `ChatClient`/模型响应，覆盖正常 JSON 解析 + Token 统计、带 Markdown 代码块包裹的容错解析、空 Diff 短路跳过 LLM 调用。
   - `ReviewCommentFormatterTest`：验证有缺陷与无缺陷（LGTM）两种 Markdown 渲染格式。
   - 保留 Day 3 全部 10 个单测并全部通过。
2. **真实端到端验证**：
   - 若本机已配置 `.env` 中的 `DEEPSEEK_API_KEY`，启动服务并用 `replay-webhook.ps1` 命中真实开源 PR，验证 DeepSeek 返回合法结构化 JSON、打印 Markdown 审查报告及真实耗时与 Token 消耗。
