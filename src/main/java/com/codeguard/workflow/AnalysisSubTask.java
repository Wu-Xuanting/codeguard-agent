package com.codeguard.workflow;

import com.codeguard.github.PrFileChange;
import com.codeguard.skill.ReviewSkill;

import java.util.List;

/**
 * Planner 拆解出的单个只读分析子任务。
 */
public record AnalysisSubTask(
        String subTaskId,
        String focusArea,
        List<PrFileChange> files,
        List<ReviewSkill> activeSkills
) {
    public AnalysisSubTask {
        files = files == null ? List.of() : List.copyOf(files);
        activeSkills = activeSkills == null ? List.of() : List.copyOf(activeSkills);
    }
}
