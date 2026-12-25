package com.codeguard.workflow;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 自定义 Analyzer 并行分析线程池配置（ADR-005）：
 * 严禁使用 Executors.newFixedThreadPool（无界队列有 OOM 风险），
 * 显式配置核心/最大线程数、有界队列、命名线程工厂与 CallerRunsPolicy 反压策略，
 * 并透传 SLF4J MDC 上下文，为 Day 14 全链路 TraceID 打好基础。
 */
@Configuration
public class AnalyzerExecutorConfig {

    public static final int CORE_POOL_SIZE = 4;
    public static final int MAX_POOL_SIZE = 8;
    public static final long KEEP_ALIVE_SECONDS = 60L;
    public static final int QUEUE_CAPACITY = 32;
    public static final String THREAD_NAME_PREFIX = "codeguard-analyzer-";

    @Bean(name = "analyzerThreadPoolExecutor", destroyMethod = "shutdown")
    public ThreadPoolExecutor analyzerThreadPoolExecutor() {
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory namedFactory = runnable -> {
            Thread thread = new Thread(runnable, THREAD_NAME_PREFIX + counter.getAndIncrement());
            thread.setDaemon(false);
            return thread;
        };

        return new ThreadPoolExecutor(
                CORE_POOL_SIZE,
                MAX_POOL_SIZE,
                KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                namedFactory,
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }

    @Bean(name = "analyzerExecutor")
    public Executor analyzerExecutor(ThreadPoolExecutor analyzerThreadPoolExecutor) {
        return wrapWithMdc(analyzerThreadPoolExecutor);
    }

    public static Executor wrapWithMdc(Executor delegate) {
        return command -> {
            Map<String, String> callerContext = MDC.getCopyOfContextMap();
            delegate.execute(() -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                try {
                    if (callerContext != null) {
                        MDC.setContextMap(callerContext);
                    } else {
                        MDC.clear();
                    }
                    command.run();
                } finally {
                    if (previous != null) {
                        MDC.setContextMap(previous);
                    } else {
                        MDC.clear();
                    }
                }
            });
        };
    }
}
