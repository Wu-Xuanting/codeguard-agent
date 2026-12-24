package com.codeguard.skill;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 暴露给 Agent 的按需翻阅 Skill 工具：
 * 若大模型在跨文件读码时发现涉及新领域（如 SQL 或并发），可按 catalog 中的 skillId 动态拉取正文。
 */
@Component
public class SkillLookupTool {

    private final SkillRegistry skillRegistry;

    public SkillLookupTool(SkillRegistry skillRegistry) {
        this.skillRegistry = skillRegistry;
    }

    @Tool(description = "Load the full checklist body of a specialized code review skill by its skillId "
            + "from the available skills catalog.")
    public String loadReviewSkill(
            @ToolParam(description = "Exact skillId from the skill catalog, e.g. 'java-concurrency-tx'")
            String skillId
    ) {
        return skillRegistry.loadSkill(skillId)
                .map(skill -> "## Skill: " + skill.meta().name() + "\n" + skill.body())
                .orElse("ERROR: Unknown skillId '" + skillId + "'. Available skills:\n"
                        + skillRegistry.formatCatalogForPrompt());
    }
}
