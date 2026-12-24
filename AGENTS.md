# AGENTS.md — CodeGuard-Agent

Java 21 + Spring Boot 3 + Spring AI 后端与 Agent 工程开源项目（服务于 2027 春招 Java 后端 & AI Agent 面试深挖）。

## 唯一真源导航（只读文档对齐，勿凭记忆猜）
- `STATUS.md`：当前迭代进度、断点与下一步唯一入口（≤40 行，每完成一阶段主动覆写）。
- `docs/PRD.md`：产品需求基线、简历卖点映射、非目标边界与面试验收追问清单。
- `docs/ROADMAP.md`：四层洋葱迭代计划（支持演进修改）。
- `docs/DECISIONS.md`：架构决策日志（ADR），记录技术选型 trade-off 与计划变更原因。
- `docs/design/`：各阶段详细设计稿（先落设计再写代码）。
- 外部只读参考（勿直接改写）：春招简历与面经主库位于 `d:\Workspace\asset-interview-kb`。

## 强制四步规范流（严禁跳过设计直接一把梭写黑盒代码）
1. **需求对齐**：对照 `docs/PRD.md` 明确本步目标、对应面试追问点，以及**本步故意不做的内容**。
2. **设计拍板**：输出核心类职责、接口契约/数据结构与关键 trade-off，写入 `docs/design/` 或更新 `docs/DECISIONS.md`，**等用户明确确认后再动手写代码**。
3. **边做边教（第一 OKR：让用户真懂且能扛住面试追问）**：讲解严格按“**① 先讲清加了什么零件 + 完整流程怎么走（给白话流程图和具体例子） → ② 再讲为什么这么设计、不这么做会出什么具体翻车现场 → ③ 面试官追问怎么答**”的顺序讲透（不甩源码切片和黑话），再落代码与自动化测试/本地验证并跑通。
4. **防黑盒快考与收口**：每步跑通后，围绕刚学懂的核心机制出 2 个面试口头抽考题确认用户真懂（答偏立刻补具象例子）；通过后勾选 `docs/ROADMAP.md`、更新 `STATUS.md`，若设计有变更同步写入 `docs/DECISIONS.md`（供跨库同步回简历与面经）。

## 计划演进权限
- 允许并鼓励在开发中发现更优工程方案、边界问题或节奏不适时，**主动提议调整 `docs/ROADMAP.md` 或 `docs/PRD.md`**。
- 调整前必须说明：① 为什么改；② 是否影响简历上的技术栈或核心卖点；获用户拍板后同步更新文档与 `docs/DECISIONS.md`。

## 教学与代码风格红线
- **第一 OKR 是用户的学习吸收度**：把用户当成初学者带，每次只聚焦当前最值钱的 2~3 个核心机制，**严禁直接甩大段源码或堆砌术语**；一律用“具象翻车例子 → 白话机制 → 面试 2 句话答法”讲透。
- 面向面试做工程：写每个模块前讲清“面试官会怎么追问这一块、为什么不用更简单的替代方案”。
- 严禁把 API Key、GitHub Token、Webhook Secret 写死进源码或提交到仓库，一律走环境变量与 `.env`（已入 `.gitignore`）。

## 本机环境与工具坑
- Windows 11 + PowerShell 5.1（勿用 `&&` 或 Linux 命令，`.bat` 禁 UTF-8 BOM）；本机已装 `JDK 21`、`Maven 3.8.8`、`Git`、`Docker`。
- 模型默认走 **DeepSeek**（OpenAI 兼容协议 `https://api.deepseek.com`）；若用 `spring-ai-starter-model-openai`，务必关掉 `spring.ai.openai.embedding.enabled=false`（DeepSeek 无兼容 embedding 端点且本项目不引入向量库）。
- Spring AI 版本优先确认 Maven Central 兼容 Spring Boot 3 的正式稳定版（1.0.x / 1.1.x），严禁使用已废弃的 `0.8.x` / `M1` 旧坐标。
