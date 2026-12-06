package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** History, course attempts and the attempt result share the counted_score name (#316). */
class CountedScoreWireNameTest {
    private static final LocalDateTime AT = LocalDateTime.parse("2026-10-09T01:00:00");

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private static AttemptDetailResponse detail(String score, String effective) {
        return new AttemptDetailResponse(UUID.randomUUID(), 2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED,
                AT, AT, AT, 30L, 1790L, score == null ? null : new BigDecimal(score),
                effective == null ? null : new BigDecimal(effective), AcademicResultStatus.PASSED, AT, false,
                null, null, null, null, null, null, null, null);
    }

    private static CourseAttemptResponse courseAttempt(String score, String effective) {
        return new CourseAttemptResponse(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                2, AttemptStatus.COMPLETED, AT, AT, AT, 30L, score == null ? null : new BigDecimal(score),
                effective == null ? null : new BigDecimal(effective), AcademicResultStatus.PASSED, false, null, null);
    }

    private static AttemptResultResponse result(String counted) {
        return new AttemptResultResponse(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, AT, AT, AT, 600L, new BigDecimal("90.00"),
                AcademicResultStatus.PASSED, null, null, null, null, null, null,
                null, null, null, null,
                counted == null ? null : new BigDecimal(counted), null, null, List.of(), null, null, List.of(),
                List.of(), null, null, false, null, null, null, null, null);
    }

    // --- History of the student ------------------------------------------------------------------

    @Test
    void theHistoryWritesTheCountedScore() {
        JsonNode tree = json(detail("90.00", "81.00"));

        assertThat(tree.get("counted_score").decimalValue()).isEqualByComparingTo("81.00");
    }

    @Test
    void theHistoryKeepsTheEffectiveScoreWithTheSameValue() {
        JsonNode tree = json(detail("90.00", "81.00"));

        assertThat(tree.get("effective_score").decimalValue())
                .isEqualByComparingTo(tree.get("counted_score").decimalValue());
    }

    @Test
    void theHistoryCountedScoreIsNullWhenTheEffectiveOneIs() {
        JsonNode tree = json(detail(null, null));

        assertThat(tree.has("counted_score")).isTrue();
        assertThat(tree.get("counted_score").isNull()).isTrue();
    }

    @Test
    void theHistoryRecordReturnsTheEffectiveScoreAsCounted() {
        AttemptDetailResponse detail = detail("70.00", "63.00");

        assertThat(detail.countedScore()).isSameAs(detail.effectiveScore());
    }

    @Test
    void theHistoryHasNoCamelCaseCountedScore() {
        assertThat(json(detail("90.00", "81.00")).has("countedScore")).isFalse();
    }

    // --- Course attempts of the professor ----------------------------------------------------------

    @Test
    void courseAttemptsWriteTheCountedScore() {
        JsonNode tree = json(courseAttempt("90.00", "72.00"));

        assertThat(tree.get("counted_score").decimalValue()).isEqualByComparingTo("72.00");
    }

    @Test
    void courseAttemptsKeepTheEffectiveScoreWithTheSameValue() {
        JsonNode tree = json(courseAttempt("50.00", "45.00"));

        assertThat(tree.get("effective_score").decimalValue()).isEqualByComparingTo("45.00");
        assertThat(tree.get("counted_score").decimalValue()).isEqualByComparingTo("45.00");
    }

    @Test
    void courseAttemptsCountedScoreIsNullWhenUngraded() {
        JsonNode tree = json(courseAttempt(null, null));

        assertThat(tree.get("counted_score").isNull()).isTrue();
    }

    @Test
    void courseAttemptRecordReturnsTheEffectiveScoreAsCounted() {
        CourseAttemptResponse attempt = courseAttempt("100.00", "100.00");

        assertThat(attempt.countedScore()).isSameAs(attempt.effectiveScore());
    }

    // --- Attempt result ----------------------------------------------------------------------------

    @Test
    void theAttemptResultWritesTheCountedScore() {
        JsonNode tree = json(result("81.00"));

        assertThat(tree.get("counted_score").decimalValue()).isEqualByComparingTo("81.00");
        assertThat(tree.get("score").decimalValue()).isEqualByComparingTo("90.00");
    }

    @Test
    void theAttemptResultWritesANullCountedScoreWhileHidden() {
        JsonNode tree = json(result(null));

        assertThat(tree.has("counted_score")).isTrue();
        assertThat(tree.get("counted_score").isNull()).isTrue();
    }

    @Test
    void theAttemptResultHasNoEffectiveScoreAlias() {
        JsonNode tree = json(result("81.00"));

        assertThat(tree.has("effective_score")).isFalse();
        assertThat(tree.has("countedScore")).isFalse();
    }
}
