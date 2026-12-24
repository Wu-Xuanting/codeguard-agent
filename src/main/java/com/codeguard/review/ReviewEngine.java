package com.codeguard.review;

import com.codeguard.core.ReviewTask;
import com.codeguard.github.FilteredPrDiff;

/**
 * 代码审查引擎策略接口（ADR-006）：
 * Layer 1 为单轮基线（SinglePassReviewEngine），Layer 2 扩展为多阶段 Agent 引擎，
 * 两者共存并通过配置切换，方便 Day 15 离线评测直接跑 A/B 对比。
 */
public interface ReviewEngine {

    ReviewResult review(ReviewTask task, FilteredPrDiff diff);
}
