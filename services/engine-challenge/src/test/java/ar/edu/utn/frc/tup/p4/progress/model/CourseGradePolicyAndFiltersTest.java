package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests covering normalization and default behaviors for {@link CourseGradeFilters}
 * and {@link CourseGradePolicy}.
 */
class CourseGradePolicyAndFiltersTest {

    @Test
    @DisplayName("CourseGradePolicy validates null rule and approval threshold bounds")
    void policyValidatesPreconditions() {
        assertThatThrownBy(() -> new CourseGradePolicy(null, 60))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("rule is required");

        assertThatThrownBy(() -> new CourseGradePolicy(CourseGradeRule.AVERAGE_ALL, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("approvalThreshold must be between");

        assertThatThrownBy(() -> new CourseGradePolicy(CourseGradeRule.AVERAGE_ALL, 101))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("approvalThreshold must be between");

        CourseGradePolicy valid = new CourseGradePolicy(CourseGradeRule.AVERAGE_MANDATORY, 70);
        assertThat(valid.rule()).isEqualTo(CourseGradeRule.AVERAGE_MANDATORY);
        assertThat(valid.approvalThreshold()).isEqualTo(70);
    }

    @Test
    @DisplayName("CourseGradePolicy resolves requested or default rule and threshold")
    void policyResolvesDefaults() {
        CourseGradePolicy policy = new CourseGradePolicy(CourseGradeRule.AVERAGE_ALL, 60);

        assertThat(policy.ruleOrDefault(null)).isEqualTo(CourseGradeRule.AVERAGE_ALL);
        assertThat(policy.ruleOrDefault(CourseGradeRule.AVERAGE_MANDATORY)).isEqualTo(CourseGradeRule.AVERAGE_MANDATORY);

        assertThat(policy.approvalThresholdOrDefault(null)).isEqualTo(60);
        assertThat(policy.approvalThresholdOrDefault(80)).isEqualTo(80);
    }

    @Test
    @DisplayName("CourseGradeFilters.empty creates filters without scope")
    void emptyFiltersHaveEmptyListsAndNullOverrides() {
        CourseGradeFilters filters = CourseGradeFilters.empty();

        assertThat(filters.studentIds()).isEmpty();
        assertThat(filters.challengeIds()).isEmpty();
        assertThat(filters.mandatoryChallengeIds()).isEmpty();
        assertThat(filters.rule()).isNull();
        assertThat(filters.approvalThreshold()).isNull();
    }

    @Test
    @DisplayName("CourseGradeFilters.of normalizes duplicate or null identifiers")
    void filtersNormalizeDuplicatesAndNulls() {
        UUID student1 = UUID.randomUUID();
        UUID student2 = UUID.randomUUID();
        UUID challenge1 = UUID.randomUUID();

        List<UUID> students = List.of(student1, student2, student1);
        List<UUID> challenges = List.of(challenge1, challenge1);

        CourseGradeFilters filters = CourseGradeFilters.of(
                students,
                challenges,
                null,
                CourseGradeRule.AVERAGE_ALL,
                75);

        assertThat(filters.studentIds()).containsExactly(student1, student2);
        assertThat(filters.challengeIds()).containsExactly(challenge1);
        assertThat(filters.mandatoryChallengeIds()).isEmpty();
        assertThat(filters.rule()).isEqualTo(CourseGradeRule.AVERAGE_ALL);
        assertThat(filters.approvalThreshold()).isEqualTo(75);
    }
}
