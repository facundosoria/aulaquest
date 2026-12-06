package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;

import org.junit.jupiter.api.Test;

import jakarta.persistence.Column;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttemptEntityTest {

    @Test
    void motorChallengeIdOfAnAttemptIsTheMotorIdOfItsVariantRow() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(PracticalChallengeEntity.builder().id("variant-1").challengeId("motor-1").build())
                .build();

        assertThat(attempt.motorChallengeId()).isEqualTo("motor-1");
    }

    @Test
    void recordsTutorSessionOnActiveAttempt() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .build();

        attempt.recordTutorSession("session-1");

        assertThat(attempt.getLlmConversationId()).isEqualTo("session-1");
    }

    @Test
    void allowsRecordingTheSameSessionIdempotently() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .llmConversationId("session-1")
                .build();

        attempt.recordTutorSession("session-1");

        assertThat(attempt.getLlmConversationId()).isEqualTo("session-1");
    }

    @Test
    void rejectsChangingAnEstablishedTutorSession() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .llmConversationId("session-1")
                .build();

        assertThatThrownBy(() -> attempt.recordTutorSession("session-2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already established");
    }

    @Test
    void rejectsBlankOrNullConversationId() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .build();

        assertThatThrownBy(() -> attempt.recordTutorSession(null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> attempt.recordTutorSession("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsRecordingTutorSessionOnSubmittedAttempt() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .build();
        attempt.recordSubmission("sha-1");

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThatThrownBy(() -> attempt.recordTutorSession("session-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("submitted attempt");
    }

    @Test
    void recordsADeadlineFreezeWithItsMarkers() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();
        Instant frozenAt = Instant.parse("2026-10-09T10:00:00Z");

        attempt.recordDeadlineFreeze("sha-1", "PROVIDER_HEAD", frozenAt);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getSubmittedSha()).isEqualTo("sha-1");
        assertThat(attempt.getSubmissionDatetime()).isEqualTo(frozenAt);
        assertThat(attempt.isFrozenByDeadline()).isTrue();
        assertThat(attempt.getFreezeHeadSource()).isEqualTo("PROVIDER_HEAD");
    }

    @Test
    void aSubmitIsNotADeadlineFreeze() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        attempt.recordSubmission("sha-1");

        assertThat(attempt.isFrozenByDeadline()).isFalse();
    }

    @Test
    void anInMemoryAttemptKeepsTheLegacyFixtureDefaultOfEnabledLlm() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        assertThat(attempt.isLlmAllowed()).isTrue();
    }

    @Test
    void anExplicitFalseSnapshotIsRetained() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").llmAllowed(false).build();

        assertThat(attempt.isLlmAllowed()).isFalse();
    }

    @Test
    void theSnapshotIsMappedNotNullAndNotUpdatable() throws Exception {
        Column column = AttemptEntity.class.getDeclaredField("llmAllowed").getAnnotation(Column.class);

        assertThat(column.name()).isEqualTo("llm_allowed");
        assertThat(column.nullable()).isFalse();
        assertThat(column.updatable()).isFalse();
        assertThatThrownBy(() -> AttemptEntity.class.getMethod("setLlmAllowed", boolean.class))
                .isInstanceOf(NoSuchMethodException.class);
    }

    @Test
    void aFrozenAttemptRefusesASecondFreezeOfEitherKind() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();
        attempt.recordDeadlineFreeze(null, "NONE", Instant.parse("2026-10-09T10:00:00Z"));

        assertThatThrownBy(() -> attempt.recordDeadlineFreeze("sha-2", "PROVIDER_HEAD", Instant.now()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> attempt.recordSubmission("sha-2")).isInstanceOf(IllegalStateException.class);
        assertThat(attempt.getSubmittedSha()).isNull();
    }

    @Test
    void recordsTheReadableRepositoryNameOnce() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        attempt.recordRepositoryName("suma-AbC-123-2", 2);

        assertThat(attempt.getRepositoryName()).isEqualTo("suma-AbC-123-2");
        assertThat(attempt.getAttemptOrdinal()).isEqualTo(2);
        assertThatThrownBy(() -> attempt.recordRepositoryName("another", 3))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnInvalidRepositoryNameOrOrdinal() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        assertThatThrownBy(() -> attempt.recordRepositoryName(null, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> attempt.recordRepositoryName("a".repeat(101), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> attempt.recordRepositoryName("name", 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> attempt.recordRepositoryName("name", 1000))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aStatementlessChallengeFreezesTheEmptyStatementAndItsLanguage() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        attempt.freezeRequirements(null, "JAVA");

        assertThat(attempt.getFrozenStatement()).isEmpty();
        assertThat(attempt.getFrozenLanguage()).isEqualTo("JAVA");
    }

    @Test
    void aFrozenStatementIsRetainedVerbatimInsteadOfRewritten() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        attempt.freezeRequirements("   ", "JAVA");

        assertThat(attempt.getFrozenStatement()).isEqualTo("   ");
    }

    @Test
    void freezingRequirementsStillRequiresTheLanguage() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        assertThatThrownBy(() -> attempt.freezeRequirements("", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> attempt.freezeRequirements("", "  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mapsTheReadableNameColumnsAsInsertOnly() throws Exception {
        Column name = AttemptEntity.class.getDeclaredField("repositoryName").getAnnotation(Column.class);
        Column ordinal = AttemptEntity.class.getDeclaredField("attemptOrdinal").getAnnotation(Column.class);

        assertThat(name.name()).isEqualTo("repository_name");
        assertThat(name.length()).isEqualTo(100);
        assertThat(name.updatable()).isFalse();
        assertThat(ordinal.name()).isEqualTo("attempt_ordinal");
        assertThat(ordinal.updatable()).isFalse();
    }

    @Test
    void keepsTheFirstRecordedFeedbackLanguageAndRejectsUnsupportedOnes() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        attempt.recordFeedbackLanguage("pt");
        attempt.recordFeedbackLanguage("en");

        assertThat(attempt.getFeedbackLanguage()).isEqualTo("pt");
        assertThatThrownBy(() -> attempt.recordFeedbackLanguage("fr")).isInstanceOf(IllegalArgumentException.class);
        assertThat(attempt.getFeedbackLanguage()).isEqualTo("pt");
    }
}
