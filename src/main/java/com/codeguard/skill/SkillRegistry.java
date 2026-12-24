package com.codeguard.skill;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Skill 注册与渐进加载仓库：
 * 启动时解析 classpath:skills/*.md 的 Frontmatter 元信息建立索引，
 * 按需通过 loadSkill(id) 返回完整正文，避免把所有规范全量塞进 System Prompt。
 */
@Component
public class SkillRegistry {

    private final Map<String, ReviewSkillMeta> metaIndex = new LinkedHashMap<>();
    private final Map<String, Resource> skillResources = new HashMap<>();

    public SkillRegistry() {
        this("classpath*:skills/*.md");
    }

    SkillRegistry(String resourcePattern) {
        loadMetadataIndex(resourcePattern);
    }

    public List<ReviewSkillMeta> listMetadata() {
        return metaIndex.values().stream()
                .sorted(Comparator.comparingInt(ReviewSkillMeta::priority).reversed()
                        .thenComparing(ReviewSkillMeta::id))
                .toList();
    }

    /**
     * 供常驻 System Prompt 使用的极简目录（绝不包含正文）。
     */
    public String formatCatalogForPrompt() {
        StringBuilder sb = new StringBuilder();
        for (ReviewSkillMeta meta : listMetadata()) {
            sb.append("- `").append(meta.id()).append("` (priority=").append(meta.priority())
                    .append("): ").append(meta.summary()).append('\n');
        }
        return sb.toString().trim();
    }

    public Optional<ReviewSkill> loadSkill(String skillId) {
        if (skillId == null || skillId.isBlank()) {
            return Optional.empty();
        }
        ReviewSkillMeta meta = metaIndex.get(skillId.trim());
        Resource resource = skillResources.get(skillId.trim());
        if (meta == null || resource == null) {
            return Optional.empty();
        }
        try {
            String raw = resource.getContentAsString(StandardCharsets.UTF_8);
            String body = extractBody(raw);
            return Optional.of(new ReviewSkill(meta, body));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load skill body: " + skillId, e);
        }
    }

    private void loadMetadataIndex(String pattern) {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            Resource[] resources = resolver.getResources(pattern);
            for (Resource resource : resources) {
                String raw = resource.getContentAsString(StandardCharsets.UTF_8);
                ReviewSkillMeta meta = parseMeta(raw, resource.getFilename());
                metaIndex.put(meta.id(), meta);
                skillResources.put(meta.id(), resource);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to scan skill resources: " + pattern, e);
        }
    }

    private ReviewSkillMeta parseMeta(String raw, String filename) {
        String normalized = raw.replace("\r\n", "\n");
        if (!normalized.startsWith("---\n")) {
            throw new IllegalArgumentException("Skill file missing YAML frontmatter: " + filename);
        }
        int endIdx = normalized.indexOf("\n---\n", 4);
        if (endIdx < 0) {
            throw new IllegalArgumentException("Skill file frontmatter not closed: " + filename);
        }

        String header = normalized.substring(4, endIdx);
        Map<String, String> fields = new HashMap<>();
        for (String line : header.split("\n")) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String key = line.substring(0, colon).trim();
                String value = line.substring(colon + 1).trim();
                fields.put(key, value);
            }
        }

        String id = fields.get("id");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Skill frontmatter missing 'id': " + filename);
        }
        String name = fields.getOrDefault("name", id);
        int priority = Integer.parseInt(fields.getOrDefault("priority", "50"));
        List<String> extensions = splitCsv(fields.get("fileExtensions"));
        List<String> keywords = splitCsv(fields.get("keywords"));
        String summary = fields.getOrDefault("summary", "");

        return new ReviewSkillMeta(id, name, priority, extensions, keywords, summary);
    }

    private String extractBody(String raw) {
        String normalized = raw.replace("\r\n", "\n");
        int endIdx = normalized.indexOf("\n---\n", 4);
        if (endIdx < 0) {
            return normalized.trim();
        }
        return normalized.substring(endIdx + 5).trim();
    }

    private List<String> splitCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
