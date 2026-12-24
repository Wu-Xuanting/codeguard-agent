---
id: exception-resource-leak
name: Exception Handling & Resource Leak Review
priority: 80
fileExtensions: .java,.kt
keywords: catch,Exception,InputStream,OutputStream,Connection,BufferedReader,Stream,close,null,Optional,get()
summary: 检查空 catch 吞异常、IO/数据库连接未关闭、Optional.get() 无判空与边界条件
---
# 异常处理与资源泄漏审查清单

1. **异常处理隐患**：
   - 检查空 `catch (Exception e) {}` 或只打 `e.printStackTrace()` 静默吞掉关键异常；
   - 检查捕获 `InterruptedException` 后是否漏掉 `Thread.currentThread().interrupt()` 恢复中断标志。
2. **资源未关闭**：
   - `InputStream` / `OutputStream` / `BufferedReader` / `Connection` / `Files.lines()` 是否使用 `try-with-resources` 自动关闭。
3. **空指针与边界条件**：
   - 检查 `Optional.get()` 未先 `isPresent()` 直接调用；
   - 检查集合/数组下标访问、除法分母、外部 API 返回 `null` body 的判空保护。
