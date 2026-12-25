package com.codeguard.workflow;

import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import com.codeguard.skill.SkillRegistry;
import com.codeguard.skill.SkillRouter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewPlannerTest {

    private final ReviewPlanner planner = new ReviewPlanner(new SkillRouter(new SkillRegistry()));

    @Test
    void plan_shouldSplitByModuleAndAttachDomainSpecificSkills() {
        FilteredPrDiff diff = new FilteredPrDiff(
                "acme", "demo", 10,
                List.of(
                        new PrFileChange("src/main/java/com/acme/order/OrderService.java", "modified", 12, 2, 14,
                                "+@Transactional\n+public synchronized void pay() {}", null, false),
                        new PrFileChange("src/main/java/com/acme/auth/AuthController.java", "modified", 8, 1, 9,
                                "+@RestController\n+log.info(password);", null, false)
                ),
                List.of(),
                false
        );

        List<AnalysisSubTask> subTasks = planner.plan(diff, 4);

        assertThat(subTasks).hasSize(2);
        assertThat(subTasks.get(0).focusArea()).isEqualTo("order");
        assertThat(subTasks.get(0).activeSkills()).extracting(s -> s.meta().id())
                .contains("java-concurrency-tx");

        assertThat(subTasks.get(1).focusArea()).isEqualTo("auth");
        assertThat(subTasks.get(1).activeSkills()).extracting(s -> s.meta().id())
                .contains("web-security-auth");
    }

    @Test
    void plan_shouldCapSubTasksWhenManyModulesChanged() {
        List<PrFileChange> files = List.of(
                new PrFileChange("src/m1/A.java", "modified", 1, 0, 1, "+a", null, false),
                new PrFileChange("src/m2/B.java", "modified", 1, 0, 1, "+b", null, false),
                new PrFileChange("src/m3/C.java", "modified", 1, 0, 1, "+c", null, false),
                new PrFileChange("src/m4/D.java", "modified", 1, 0, 1, "+d", null, false),
                new PrFileChange("src/m5/E.java", "modified", 1, 0, 1, "+e", null, false)
        );
        FilteredPrDiff diff = new FilteredPrDiff("acme", "demo", 11, files, List.of(), false);

        List<AnalysisSubTask> subTasks = planner.plan(diff, 3);

        assertThat(subTasks).hasSize(3);
        int totalFiles = subTasks.stream().mapToInt(t -> t.files().size()).sum();
        assertThat(totalFiles).isEqualTo(5);
    }
}
