# Day 5 详细设计：按需读码 Tool 集（本地浅克隆工作区 + 文件树 + 搜索 + 按行切片）

> **对应阶段**：Layer 2（Context 工程与多阶段工作流）第 1 步  
> **前置决策**：遵循 `ADR-001`（无向量库）、`ADR-007`（本地浅克隆隔离工作区）

---

## 1. 需求对齐与边界

### 本步目标
1. 抽象 `RepoWorkspace`（只读代码工作区）与 `WorkspaceManager`，实现基于 `git` 的本地临时浅克隆 + 检出指定 `headSha`（支持自动清理与复用）。
2. 实现 **路径安全守卫 `WorkspacePathGuard`**：强制校验所有相对路径不可穿越工作区根目录，并阻断符号链接逃逸。
3. 封装 **3 个受控只读代码工具**（通过 Spring AI `@Tool` 暴露给 Agent 自主调用）：
   - `listFiles(subDir, maxDepth)`：获取仓库文件树（过滤 `.git` / `target` / `node_modules` 等噪音目录，上限 200 条）。
   - `searchCode(keyword, subDir)`：在工作区内按关键词搜索文本文件，返回 `file:line: snippet`（跳过二进制与超大文件，上限 50 条命中）。
   - `readFileLines(relativePath, startLine, endLine)`：按行切片读取代码，返回带真实行号前缀的代码片段（单次硬上限 200 行，防撑爆上下文）。

### 对应面试追问点（`P-CG2` 前半段）
- 为什么不用向量数据库（`pgvector`）或 GitHub Code Search API，而用“本地浅克隆 + 文件树 + 关键词搜索 + 按行切片”？
- 如果恶意 PR 的代码注释里藏了 Prompt 注入（比如让模型读 `../../.env` 或 `/etc/passwd`），怎么防路径穿越？
- 为什么 `readFileLines` 要强制按行切片并限制单次最多读 200 行，还要在每行前面拼真实行号？

### 本步故意不做
- 不做 Skill 渐进披露与超长日志摘要压缩（Day 6）。
- 不做 Planner-Analyzer-Verifier 多阶段编排与自定义线程池（Day 7-8）。
- 不做 Harness Hooks 工具门禁与 Docker 沙箱（Day 9-10）。

---

## 2. 包结构与核心类契约

```text
src/main/java/com/codeguard/tools/
├── WorkspacePathGuard.java      # 路径规范化 + 根目录前缀校验 + 软链接逃逸阻断
├── RepoWorkspace.java           # 只读工作区契约（listFiles / searchCode / readFileLines / rootPath）
├── LocalRepoWorkspace.java      # 基于本地目录的实现（零外部依赖，单测可直接用 @TempDir 验证）
├── GitWorkspaceManager.java     # 负责 git init/fetch --depth=1 <headSha> 检出到隔离临时目录并清理
└── ReadonlyCodeTools.java       # 包装 RepoWorkspace，通过 Spring AI @Tool 暴露给 ChatClient
```

### 核心安全与配额约束（可配置）
- **根目录隔离**：`WorkspacePathGuard.resolveSafe(root, relativePath)`：
  1. 拒绝绝对路径、空字节 `\0`；
  2. `Path candidate = root.resolve(relativePath).normalize()`；
  3. 校验 `candidate.startsWith(root)`；
  4. 若文件存在，进一步用 `candidate.toRealPath()` 校验其真实物理路径仍位于 `root.toRealPath()` 之下（阻断符号链接指向宿主机敏感文件）。
- **工具硬上限**：
  - `listFiles`：默认 `maxDepth=4`，最多返回 `200` 条路径，超出附加 `... [truncated, narrow subDir]`。
  - `searchCode`：跳过二进制文件（前 8KB 含 `\0` 字节）及超过 `1 MB` 的大文件，最多返回 `50` 条匹配（每行截断至 200 字符）。
  - `readFileLines`：`startLine` 1-based，单次最多 `200` 行；若请求跨度超过 200 行，自动截断到 `startLine + 199` 并在末尾提示“如需继续请翻页”；每行格式化为 `12 | public void foo()`，让模型拿到**精确真实行号**。

---

## 3. 验证与验收标准

1. **单元测试（`mvn test`，全部基于 JUnit `@TempDir` 本地毫秒级跑通）**：
   - `WorkspacePathGuardTest`：正常相对路径放行；`../.env`、绝对路径 `C:\Windows\...`、嵌套 `a/../../b` 全部抛出 `SecurityException` 拦截。
   - `LocalRepoWorkspaceTest`：文件树过滤 `.git`/`target`；跨文件关键词搜索返回准确 `文件:行号:内容`；按行切片返回真实行号且超过 200 行自动截断。
   - `ReadonlyCodeToolsTest`：验证 Spring AI `@Tool` 包装层返回给模型的格式化文本清晰可控，且非法路径返回明确受控错误而非暴露宿主机堆栈。
2. **Git 浅克隆集成验证**：
   - 使用 `GitWorkspaceManager` 在本机临时目录对当前仓库或公开小仓库执行浅检出并调用工具查文件/读行，验证检出与清理无残留。
