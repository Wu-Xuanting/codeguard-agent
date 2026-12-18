# Day 3 详细设计：工程初始化 + Webhook 验签 + GitHub Diff 拉取与过滤

> **对应阶段**：Layer 1（最小可跑闭环 MVP）第 1 步  
> **前置决策**：遵循 `ADR-002`、`ADR-003`、`ADR-004`、`ADR-006`

---

## 1. 需求对齐与边界

### 本步目标
1. 初始化干净的 Maven 工程（Java 21 + Spring Boot `3.5.16` + `spring-ai-bom 1.1.8` 依赖管理占位）。
2. 实现符合 GitHub 官方规范的 **HMAC-SHA256 常量时间验签器** 与 `POST /api/webhooks/github` 入口。
3. 实现基于 Spring `RestClient` 的 **GitHub PR Diff 拉取客户端** 与 **噪音过滤清洗器**。
4. 预留 `ReviewTaskDispatcher` 策略接口（Day 3 挂同步日志实现，Day 4 挂单轮 LLM Review，Layer 4 切 Kafka）。
5. 提供 PowerShell 5.1 兼容的 **真实签名本地回放脚本**，可零公网延迟命中任意公开 GitHub PR。

### 对应面试追问点
- **`P-CG4`（验签安全）**：为什么必须对 HTTP 原始 `byte[]` 做 HMAC 而不是反序列化后的 JSON？为什么不能用 `String.equals` 比对签名（防计时侧信道攻击）？
- **`P-CG2`（上下文净化）**：为什么在进入 LLM 前就要过滤锁文件、二进制和超长 Patch？为什么选 Spring `RestClient` 而非 `RestTemplate`/`WebClient`？

### 本步故意不做（严禁越界）
- 不引入 MySQL、Redis、Kafka、Docker 任何 Java 依赖。
- 不引入 `spring-ai-starter-model-openai` 与 LLM 调用代码（留给 Day 4，避免未配 `DEEPSEEK_API_KEY` 阻塞 Day 3 启动）。
- 不写 PR Comment 回写逻辑（留给 Day 4）。

---

## 2. 技术栈与包结构

### Maven 核心选型
- **Parent**：`org.springframework.boot:spring-boot-starter-parent:3.5.16`
- **Java**：`21`（全面使用 `record` 承载不可变 DTO，零 Lombok 编译期侵入）
- **BOM 占位**：`<dependencyManagement>` 预引入 `org.springframework.ai:spring-ai-bom:1.1.8`（Day 4 引入 Starter 时免配版本）
- **Day 3 依赖**：`spring-boot-starter-web`、`spring-boot-starter-validation`、`spring-boot-starter-test`

### 包结构（面向四层演进）
```text
src/main/java/com/codeguard/
├── CodeGuardApplication.java
├── config/
│   ├── CodeguardProperties.java      # 绑定 webhook / github / diff 过滤配置
│   └── GithubClientConfig.java       # 配置带超时与默认 Header 的 RestClient
├── webhook/
│   ├── WebhookSignatureVerifier.java # HMAC-SHA256 验签（常量时间比对）
│   ├── PullRequestWebhookPayload.java# GitHub pull_request 事件最小结构 DTO
│   └── GithubWebhookController.java  # POST /api/webhooks/github
├── github/
│   ├── PrFileChange.java             # GitHub /pulls/{n}/files 单文件记录
│   ├── FilteredPrDiff.java           # 清洗后的 Diff 集合 + 被过滤文件清单
│   ├── DiffFilter.java               # 锁文件/二进制/超长 Patch 过滤与截断
│   └── GithubDiffClient.java         # RestClient 拉取分页文件变更
└── core/
    ├── ReviewTask.java               # 标准化审查任务上下文（含 deliveryId/repo/pr/sha）
    ├── ReviewTaskDispatcher.java     # 策略接口（L1 同步 -> L4 Kafka）
    └── LoggingReviewTaskDispatcher.java # Day 3 默认实现：拉取 Diff 并结构化输出日志
```

---

## 3. 核心类契约与关键 Trade-off

### 3.1 `WebhookSignatureVerifier`
- **契约**：`boolean verify(byte[] rawPayload, String signatureHeader)`
- **关键细节**：
  - 强依赖**原始请求体字节数组** `byte[]`，避免 JSON 反序列化重排导致签名失效。
  - 校验 `signatureHeader` 非空且以 `sha256=` 开头、剩余为合法 64 位 Hex。
  - 使用 `javax.crypto.Mac`（`HmacSHA256`）计算预期摘要后，通过 `MessageDigest.isEqual(expectedBytes, actualBytes)` 做**常量时间比较**，防 Timing Attack。

### 3.2 `GithubWebhookController`
- **端点**：`POST /api/webhooks/github`
- **输入**：`@RequestBody byte[] rawBody`、`X-GitHub-Event`、`X-Hub-Signature-256`、`X-GitHub-Delivery`
- **行为矩阵**：
  - 验签失败 → `401 Unauthorized`
  - 非 `pull_request` 事件（如 `ping`）→ `200 OK`（`status: ignored`）
  - `pull_request` 但 `action` 不在 `{opened, synchronize, reopened}` → `200 OK`（`status: ignored`）
  - 合法 PR 变更事件 → 构造 `ReviewTask` 交给 `ReviewTaskDispatcher.dispatch(task)` → 返回 `202 Accepted`（包含 `deliveryId`、仓库、PR 号与 `headSha`）

### 3.3 `GithubDiffClient` & `DiffFilter`
- **API 端点**：`GET /repos/{owner}/{repo}/pulls/{prNumber}/files?per_page=100&page={page}`
- **鉴权与超时**：
  - `GITHUB_TOKEN` 非空时自动附加 `Authorization: Bearer <token>`（限额从 60/h 提至 5000/h）；留空时可直拉公开仓库 PR。
  - 显式配置 `connectTimeout=5s`、`readTimeout=15s`，最多翻页 3 页（300 文件硬上限防超大 PR 拖死）。
- **过滤规则（`DiffFilter`）**：
  - `patch == null || patch.isBlank()`（二进制文件、纯重命名或 GitHub 省略的超大文件）→ 过滤并记录原因 `NO_PATCH`。
  - 命中锁文件/构建产物白名单外规则（`package-lock.json`、`yarn.lock`、`pnpm-lock.yaml`、`bun.lock`、`Cargo.lock`、`go.sum`、`*.min.js`、`*.min.css`、`*.map`、`dist/`、`build/` 等）→ 过滤并记录原因 `IGNORED_PATH`。
  - 单文件 `patch.length() > maxPatchChars`（默认 `8000`）→ 截断并追加 `\n... [TRUNCATED by CodeGuard]`，避免单文件撑爆后续 Prompt 上下文。

### 3.4 本地回放脚本 `scripts/replay-webhook.ps1`
- 兼容 Windows PowerShell 5.1（无 `&&`、UTF-8 字节直算 HMAC）。
- 用法示例：`.\scripts\replay-webhook.ps1 -Owner spring-projects -Repo spring-petclinic -PrNumber 1500`
- 读取 `.env`（或默认 `codeguard-local-dev-secret`），计算真实 `X-Hub-Signature-256`，直接命中本地 `POST /api/webhooks/github`。

---

## 4. 验证与验收标准

1. **单元测试全部通过（`mvn test`）**：
   - `WebhookSignatureVerifierTest`：正确签名、篡改 Body、错误 Secret、缺少 `sha256=` 前缀、非法 Hex/空值。
   - `DiffFilterTest`：正常源码保留、锁文件过滤、二进制/无 patch 过滤、超长 patch 截断标记。
   - `GithubWebhookControllerTest`（MockMvc）：401 拒绝伪造请求、200 忽略 `ping` 与 `closed`、202 正常分发 `opened`/`synchronize`。
2. **真实开源 PR 回放验真**：
   - 启动 `CodeGuardApplication`，运行 `scripts/replay-webhook.ps1` 命中 1 个真实 GitHub 公开 PR，控制台打印出拉取并清洗后的文件清单、过滤统计与 Patch 预览。
