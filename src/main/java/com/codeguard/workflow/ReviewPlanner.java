package com.codeguard.workflow;

import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import com.codeguard.skill.ReviewSkill;
import com.codeguard.skill.SkillRouter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 第 1 阶段 Planner（规划员）：
 * 按改动文件的目录/模块影响面把大 PR 拆分为多个独立只读子任务，
 * 为每个子任务独立路由最相关的 Skill（最多 2 份），并限制最大子任务数防并发打爆配额。
 */
@Component
public class ReviewPlanner {

    public static final int DEFAULT_MAX_SUB_TASKS = 4;

    private final SkillRouter skillRouter;

    public ReviewPlanner(SkillRouter skillRouter) {
        this.skillRouter = skillRouter;
    }

    public List<AnalysisSubTask> plan(FilteredPrDiff diff) {
        return plan(diff, DEFAULT_MAX_SUB_TASKS);
    }

    public List<AnalysisSubTask> plan(FilteredPrDiff diff, int maxSubTasks) {
        if (diff == null || diff.keptFiles().isEmpty() || maxSubTasks <= 0) {
            return List.of();
        }

        // 先按目录模块分组
        Map<String, List<PrFileChange>> byModule = new LinkedHashMap<>();
        for (PrFileChange file : diff.keptFiles()) {
            String groupKey = extractModuleKey(file.filename());
            byModule.computeIfAbsent(groupKey, k -> new ArrayList<>()).add(file);
        }

        // 若模块数超过上限，将多余模块按轮询合并到前 maxSubTasks 个桶中，避免并发数失控
        List<Map.Entry<String, List<PrFileChange>>> entries = new ArrayList<>(byModule.entrySet());
        List<String> bucketNames = new ArrayList<>();
        List<List<PrFileChange>> buckets = new ArrayList<>();

        for (int i = 0; i < entries.size(); i++) {
            Map.Entry<String, List<PrFileChange>> entry = entries.get(i);
            if (i < maxSubTasks) {
                bucketNames.add(entry.getKey());
                buckets.add(new ArrayList<>(entry.getValue()));
            } else {
                int targetIdx = i % maxSubTasks;
                buckets.get(targetIdx).addAll(entry.getValue());
                bucketNames.set(targetIdx, bucketNames.get(targetIdx) + " + " + entry.getKey());
            }
        }

        List<AnalysisSubTask> subTasks = new ArrayList<>(buckets.size());
        for (int i = 0; i < buckets.size(); i++) {
            List<PrFileChange> groupFiles = buckets.get(i);
            FilteredPrDiff subDiff = new FilteredPrDiff(
                    diff.owner(), diff.repo(), diff.prNumber(),
                    groupFiles, List.of(), diff.truncatedByPageLimit()
            );
            List<ReviewSkill> activeSkills = skillRouter.route(subDiff);
            subTasks.add(new AnalysisSubTask(
                    "subtask-" + (i + 1),
                    bucketNames.get(i),
                    groupFiles,
                    activeSkills
            ));
        }

        return List.copyOf(subTasks);
    }

    private String extractModuleKey(String filename) {
        if (filename == null || filename.isBlank()) {
            return "root";
        }
        String normalized = filename.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        if (lastSlash <= 0) {
            return "root";
        }
        String dir = normalized.substring(0, lastSlash);
        // 聚到最后一级父目录名，避免同包下每个文件各起一个任务
        int prevSlash = dir.lastIndexOf('/');
        return prevSlash >= 0 ? dir.substring(prevSlash + 1) : dir;
    }
}
