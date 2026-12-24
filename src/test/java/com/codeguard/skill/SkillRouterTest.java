package com.codeguard.skill;

import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SkillRouterTest {

    private final SkillRegistry registry = new SkillRegistry();
    private final SkillRouter router = new SkillRouter(registry);

    @Test
    void route_shouldReturnEmptyForUnrelatedMarkdownPr() {
        FilteredPrDiff docsDiff = new FilteredPrDiff(
                "acme", "demo", 1,
                List.of(new PrFileChange("README.md", "modified", 5, 1, 6, "+Updated docs for @Transactional", null, false)),
                List.of(),
                false
        );

        List<ReviewSkill> active = router.route(docsDiff);
        assertThat(active).isEmpty();
        assertThat(router.formatActiveSkillsForPrompt(active)).isEmpty();
    }

    @Test
    void route_shouldActivateConcurrencySkillForTransactionalAndSynchronizedJavaDiff() {
        FilteredPrDiff javaDiff = new FilteredPrDiff(
                "acme", "demo", 2,
                List.of(new PrFileChange(
                        "src/OrderService.java", "modified", 10, 2, 12,
                        "+@Transactional\n+public synchronized void placeOrder() {}",
                        null, false)),
                List.of(),
                false
        );

        List<ReviewSkill> active = router.route(javaDiff);
        assertThat(active).hasSize(1);
        assertThat(active.get(0).meta().id()).isEqualTo("java-concurrency-tx");
        assertThat(router.formatActiveSkillsForPrompt(active))
                .contains("ACTIVE REVIEW SKILLS")
                .contains("Java 并发与事务审查清单");
    }

    @Test
    void route_shouldCapAtTwoSkillsWhenMultipleDomainsMatch() {
        FilteredPrDiff multiDomainDiff = new FilteredPrDiff(
                "acme", "demo", 3,
                List.of(new PrFileChange(
                        "src/AdminController.java", "modified", 30, 0, 30,
                        "+@RestController\n+@Transactional\n+synchronized (this) {\n"
                                + "+  jdbcTemplate.query(\"SELECT * FROM users WHERE name = \" + token);\n"
                                + "+  try { stream.close(); } catch (Exception e) {}\n+}",
                        null, false)),
                List.of(),
                false
        );

        List<ReviewSkill> active = router.route(multiDomainDiff);
        assertThat(active).hasSize(2);
    }
}
