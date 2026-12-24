package com.codeguard.skill;

import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Skill 路由器与冲突治理器：
 * 根据 PR Diff 的文件后缀 + 命中关键词打分，仅按需加载最相关的最多 2 份 Skill 正文；
 * 未命中时不消耗任何正文 Token，多份命中时按命中分与优先级裁决，防规则冲突与注意力稀释。
 */
@Component
public class SkillRouter {

    public static final int DEFAULT_MAX_ACTIVE_SKILLS = 2;

    private final SkillRegistry skillRegistry;

    public SkillRouter(SkillRegistry skillRegistry) {
        this.skillRegistry = skillRegistry;
    }

    public List<ReviewSkill> route(FilteredPrDiff diff) {
        return route(diff, DEFAULT_MAX_ACTIVE_SKILLS);
    }

    public List<ReviewSkill> route(FilteredPrDiff diff, int maxActiveSkills) {
        if (diff == null || diff.keptFiles().isEmpty() || maxActiveSkills <= 0) {
            return List.of();
        }

        List<ScoredSkill> scored = new ArrayList<>();
        for (ReviewSkillMeta meta : skillRegistry.listMetadata()) {
            int score = scoreSkill(meta, diff.keptFiles());
            if (score > 0) {
                scored.add(new ScoredSkill(meta, score));
            }
        }

        scored.sort(Comparator
                .comparingInt(ScoredSkill::score).reversed()
                .thenComparing(Comparator.comparingInt((ScoredSkill s) -> s.meta().priority()).reversed())
                .thenComparing(s -> s.meta().id()));

        List<ReviewSkill> active = new ArrayList<>();
        for (ScoredSkill candidate : scored) {
            if (active.size() >= maxActiveSkills) {
                break;
            }
            skillRegistry.loadSkill(candidate.meta().id()).ifPresent(active::add);
        }
        return List.copyOf(active);
    }

    /**
     * 将激活的 Skill 正文格式化为可注入 Prompt 的区块（包含冲突裁决声明）。
     */
    public String formatActiveSkillsForPrompt(List<ReviewSkill> activeSkills) {
        if (activeSkills == null || activeSkills.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("=== ACTIVE REVIEW SKILLS (Higher priority rules take precedence if conflicts arise) ===\n");
        for (ReviewSkill skill : activeSkills) {
            sb.append("\n## Skill: ").append(skill.meta().name())
                    .append(" [id=").append(skill.meta().id())
                    .append(", priority=").append(skill.meta().priority()).append("]\n");
            sb.append(skill.body()).append('\n');
        }
        return sb.toString().trim();
    }

    private int scoreSkill(ReviewSkillMeta meta, List<PrFileChange> files) {
        int totalHits = 0;
        for (PrFileChange file : files) {
            if (!matchesExtension(meta.fileExtensions(), file.filename())) {
                continue;
            }
            String patch = file.patch();
            if (patch == null || patch.isBlank()) {
                continue;
            }
            String lowerPatch = patch.toLowerCase(Locale.ROOT);
            for (String keyword : meta.keywords()) {
                if (lowerPatch.contains(keyword.toLowerCase(Locale.ROOT))) {
                    totalHits++;
                }
            }
        }
        return totalHits;
    }

    private boolean matchesExtension(List<String> extensions, String filename) {
        if (extensions.isEmpty()) {
            return true;
        }
        if (filename == null) {
            return false;
        }
        String lower = filename.toLowerCase(Locale.ROOT);
        for (String ext : extensions) {
            if (lower.endsWith(ext.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private record ScoredSkill(ReviewSkillMeta meta, int score) {
    }
}
