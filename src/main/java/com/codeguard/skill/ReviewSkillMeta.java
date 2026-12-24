package com.codeguard.skill;

import java.util.List;

/**
 * 常驻上下文的 Skill 轻量元信息索引（每条仅 ~20 Token），
 * 正文不在启动时塞进 System Prompt，仅在命中路由或模型主动查询时按需加载。
 */
public record ReviewSkillMeta(
        String id,
        String name,
        int priority,
        List<String> fileExtensions,
        List<String> keywords,
        String summary
) {
    public ReviewSkillMeta {
        fileExtensions = fileExtensions == null ? List.of() : List.copyOf(fileExtensions);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
    }
}
