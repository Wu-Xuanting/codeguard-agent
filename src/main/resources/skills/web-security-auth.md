---
id: web-security-auth
name: Web Security & Auth Review
priority: 98
fileExtensions: .java,.kt,.yml,.yaml,.properties
keywords: @RestController,@PostMapping,@GetMapping,password,secret,token,Authorization,Path.of,Paths.get,ObjectInputStream,Runtime.getRuntime,ProcessBuilder,Signature
summary: 检查越权访问、密钥硬编码、敏感日志泄露、路径穿越、命令注入与不安全反序列化
---
# Web 安全与鉴权审查清单

1. **凭证与敏感信息泄露**：
   - 严禁将 API Key、数据库密码、JWT Secret 硬编码在源码或提交到配置；
   - 检查日志输出是否把 `password`、`token`、`Authorization` 头或用户隐私原样打印。
2. **注入与越权**：
   - 外部输入拼入文件路径时是否做 `normalize()` + 根目录前缀校验防路径穿越；
   - 外部输入拼入 `ProcessBuilder` / `Runtime.exec` 是否存在命令注入；
   - 写操作接口（修改/删除）是否校验当前登录用户对目标资源的归属权（防 IDOR 越权）。
3. **签名与反序列化**：
   - Webhook/Token 签名校验必须使用常量时间比对（`MessageDigest.isEqual`）；
   - 禁止对不可信输入使用 Java 原生 `ObjectInputStream` 反序列化。
