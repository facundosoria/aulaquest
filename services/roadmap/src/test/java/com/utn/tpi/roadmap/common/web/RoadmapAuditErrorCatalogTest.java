package com.utn.tpi.roadmap.common.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.assertThat;

/** Newly introduced Roadmap business refusals must not become INTERNAL_ERROR. */
class RoadmapAuditErrorCatalogTest {
    @ParameterizedTest
    @MethodSource("businessErrors")
    void functionalRefusalHasItsOwnWireCode(String key, String expectedCode) {
        assertThat(ErrorCatalog.resolve(key).code()).isEqualTo(expectedCode);
    }

    @Test
    void criterionAndRangeParametersKeepTheirMeaning() {
        assertThat(ErrorCatalog.resolve("badge.value-out-of-range", "MAX_STREAK", 365).params())
                .containsEntry("criterion", "MAX_STREAK").containsEntry("max", 365);
        assertThat(ErrorCatalog.resolve("student-exception.student-not-enrolled", "student").params())
                .containsEntry("student_id", "student");
    }

    @Test
    void individualExceptionContextUsesOnlySnakeCase() {
        assertThat(ErrorCatalog.resolve("student-exception.empty", "node").params())
                .containsEntry("node_id", "node").doesNotContainKey("nodeId");
        assertThat(ErrorCatalog.resolve("student-exception.concurrent-save", "node").params())
                .containsEntry("node_id", "node");
        assertThat(ErrorCatalog.resolve("student-exception.until-not-future", "node").params())
                .containsEntry("node_id", "node");
    }

    @Test
    void incompleteArgumentsDoNotTurnAFunctionalRefusalIntoAnException() {
        assertThat(ErrorCatalog.resolve("badge.value-out-of-range").params()).isEmpty();
        assertThat(ErrorCatalog.resolve("student-exception.student-not-enrolled").params()).isEmpty();
    }

    private static Stream<Arguments> businessErrors() {
        return Stream.of(
            Arguments.of("badge.not-system", "ROADMAP_BADGE_NOT_SYSTEM"),
            Arguments.of("badge.duplicate-rule", "ROADMAP_BADGE_DUPLICATE_RULE"),
            Arguments.of("badge.value-out-of-range", "ROADMAP_BADGE_VALUE_OUT_OF_RANGE"),
            Arguments.of("badge.criterion-not-allowed", "ROADMAP_BADGE_CRITERION_NOT_ALLOWED"),
            Arguments.of("dialogues.too-large", "ROADMAP_DIALOGUES_TOO_LARGE"),
            Arguments.of("character.invalid-json", "ROADMAP_CHARACTER_INVALID_JSON"),
            Arguments.of("student-exception.empty", "ROADMAP_STUDENT_EXCEPTION_EMPTY"),
            Arguments.of("student-exception.until-not-future", "ROADMAP_STUDENT_EXCEPTION_UNTIL_NOT_FUTURE"),
            Arguments.of("student-exception.student-not-enrolled", "ROADMAP_STUDENT_EXCEPTION_STUDENT_NOT_ENROLLED"),
            Arguments.of("student-exception.concurrent-save", "ROADMAP_STUDENT_EXCEPTION_CONCURRENT_SAVE"));
    }
}
