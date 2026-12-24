package com.codeguard.review;

import com.codeguard.core.ReviewTask;

/**
 * 审查结果发布策略接口（ADR-006）：
 * 默认 dry-run 本地演习打印，防止调试时误发评论污染外部开源仓库；
 * 切换为 github 时调用 GitHub PR Comment API 真实回写。
 */
public interface ReviewPublisher {

    void publish(ReviewTask task, ReviewResult result);
}
