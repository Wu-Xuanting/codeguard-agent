package com.codeguard.core;

/**
 * 审查任务分发策略接口（ADR-006）：
 * Layer 1 同步直调，Layer 4 无缝切换为 Kafka Producer，Controller 零改动。
 */
public interface ReviewTaskDispatcher {

    void dispatch(ReviewTask task);
}
