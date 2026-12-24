---
id: java-concurrency-tx
name: Java Concurrency & Transaction Review
priority: 100
fileExtensions: .java,.kt
keywords: @Transactional,synchronized,volatile,CompletableFuture,ThreadPoolExecutor,Executors,ConcurrentHashMap,Lock,Atomic,ThreadLocal
summary: 检查 Java 并发安全、线程池配置、ThreadLocal 泄漏与 Spring @Transactional 事务失效坑
---
# Java 并发与事务审查清单

1. **Spring `@Transactional` 常见失效**：
   - 同类内部 `this.method()` 自调用绕过代理导致事务不生效；
   - 方法为 `private` / `final` 或异常被 `try-catch` 吞掉未抛出；
   - 默认仅对 `RuntimeException` / `Error` 回滚，检查是否漏配 `rollbackFor = Exception.class`。
2. **线程池与异步并发**：
   - 禁止使用 `Executors.newFixedThreadPool` / `newCachedThreadPool`（无界队列或无限线程导致 OOM）；
   - `CompletableFuture` 异步调用是否指定了自定义线程池而非默认 `ForkJoinPool.commonPool()`；
   - `ThreadLocal` / `MDC` 使用后是否在 `finally` 中清理，防止线程池复用造成脏数据或内存泄漏。
3. **锁与共享状态**：
   - 检查非线程安全集合（`HashMap`、`ArrayList`、`SimpleDateFormat`）在多线程中共享写入；
   - 检查锁粒度过大或在持有锁期间执行远程 RPC / 数据库慢操作。
