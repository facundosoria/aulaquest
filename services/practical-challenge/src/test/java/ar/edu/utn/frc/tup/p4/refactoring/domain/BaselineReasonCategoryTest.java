package ar.edu.utn.frc.tup.p4.refactoring.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BaselineReasonCategoryTest {

    @Test
    void onlyTerminalRunsHaveACategory() {
        assertThat(BaselineReasonCategory.from(BaselineStatus.READY, null)).isNull();
        assertThat(BaselineReasonCategory.from(BaselineStatus.PENDING, null)).isNull();
    }

    @Test
    void everyKnownTerminalOutcomeMapsToItsCategory() {
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.OMITTED_TESTS))
                .isEqualTo(BaselineReasonCategory.OMITTED_TESTS);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.STARTER_FAILS))
                .isEqualTo(BaselineReasonCategory.TESTS_FAILED);
        assertThat(BaselineReasonCategory.from(BaselineStatus.FAILED,
                BaselineOutcome.COMPILATION_PREFIX + "cannot find symbol"))
                .isEqualTo(BaselineReasonCategory.COMPILATION_FAILED);
        assertThat(BaselineReasonCategory.from(BaselineStatus.FAILED, BaselineOutcome.INCOMPLETE_RUN))
                .isEqualTo(BaselineReasonCategory.TIMEOUT);
        assertThat(BaselineReasonCategory.from(BaselineStatus.FAILED, BaselineOutcome.CUT_SHORT))
                .isEqualTo(BaselineReasonCategory.TIMEOUT);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.NO_METRICS))
                .isEqualTo(BaselineReasonCategory.METRICS_UNAVAILABLE);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID,
                "The refactoring analyzer is not available for the challenge language"))
                .isEqualTo(BaselineReasonCategory.METRICS_UNAVAILABLE);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.NO_TEST))
                .isEqualTo(BaselineReasonCategory.MISSING_TESTS);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.NO_TESTS))
                .isEqualTo(BaselineReasonCategory.MISSING_TESTS);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.NO_POLICY))
                .isEqualTo(BaselineReasonCategory.INVALID_POLICY);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.BAD_REPOSITORY))
                .isEqualTo(BaselineReasonCategory.INVALID_TEMPLATE);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID,
                "The template is incomplete: tests/refactoring.yml"))
                .isEqualTo(BaselineReasonCategory.INVALID_TEMPLATE);
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, BaselineOutcome.NO_TOOLCHAIN))
                .isEqualTo(BaselineReasonCategory.SANDBOX_FAILURE);
        assertThat(BaselineReasonCategory.from(BaselineStatus.FAILED,
                "The sandbox failed while running the starter; run it again"))
                .isEqualTo(BaselineReasonCategory.SANDBOX_FAILURE);
        assertThat(BaselineReasonCategory.from(BaselineStatus.FAILED,
                "The sandbox returned no execution id; run the starter again"))
                .isEqualTo(BaselineReasonCategory.SANDBOX_FAILURE);
        assertThat(BaselineReasonCategory.from(BaselineStatus.FAILED,
                "No runner is configured for the sandbox mode"))
                .isEqualTo(BaselineReasonCategory.SANDBOX_FAILURE);
    }

    @Test
    void anUnknownOrLegacyTerminalReasonKeepsTheGenericFallback() {
        assertThat(BaselineReasonCategory.from(BaselineStatus.INVALID, "legacy text"))
                .isEqualTo(BaselineReasonCategory.OTHER);
        assertThat(BaselineReasonCategory.from(BaselineStatus.FAILED, null))
                .isEqualTo(BaselineReasonCategory.OTHER);
    }

    @Test
    void theCategoryVocabularyIsStable() {
        assertThat(List.of(BaselineReasonCategory.values())).containsExactly(
                BaselineReasonCategory.OMITTED_TESTS,
                BaselineReasonCategory.TESTS_FAILED,
                BaselineReasonCategory.COMPILATION_FAILED,
                BaselineReasonCategory.TIMEOUT,
                BaselineReasonCategory.SANDBOX_FAILURE,
                BaselineReasonCategory.METRICS_UNAVAILABLE,
                BaselineReasonCategory.MISSING_TESTS,
                BaselineReasonCategory.INVALID_POLICY,
                BaselineReasonCategory.INVALID_TEMPLATE,
                BaselineReasonCategory.OTHER);
    }
}
