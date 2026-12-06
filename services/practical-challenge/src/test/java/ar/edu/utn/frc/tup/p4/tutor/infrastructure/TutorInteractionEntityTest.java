package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServerException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for {@link TutorInteractionEntity} domain logic. */
class TutorInteractionEntityTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String CHALLENGE_ID = "challenge-1";
    private static final String LEARNER_ID = "student-1";
    private static final UUID UPSTREAM_KEY = UUID.randomUUID();
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UUID CLIENT_REQUEST_ID = UUID.randomUUID();

    private TutorInteractionEntity newEntity() {
        var request = new TutorInteractionRequest(ATTEMPT_ID, LEARNER_ID, "What is recursion?",
                UPSTREAM_KEY, SESSION_ID, CLIENT_REQUEST_ID);
        var command = new TutorMessageCommand(ATTEMPT_ID, CHALLENGE_ID, null, LEARNER_ID,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.LOW,
                "What is recursion?", null, null);
        return new TutorInteractionEntity(request, command);
    }

    @Test
    void constructorSetsPendingStatus() {
        var entity = newEntity();

        assertThat(entity.pending()).isTrue();
        assertThat(entity.getOutcome()).isEqualTo(TutorInteractionOutcome.PENDING);
    }

    @Test
    void completeSetsOutcomeMessageAndConversation() {
        var entity = newEntity();
        var response = new TutorMessage("Recursion is a function calling itself.", TutorState.COMPLETED, "conv-1");

        entity.complete(response);

        assertThat(entity.getOutcome()).isEqualTo(TutorInteractionOutcome.COMPLETED);
        assertThat(entity.getResponseMessage()).isEqualTo("Recursion is a function calling itself.");
        assertThat(entity.getResponseConversationId()).isEqualTo("conv-1");
        assertThat(entity.getFinishedAt()).isNotNull();
        assertThat(entity.pending()).isFalse();
    }

    @Test
    void failSetsOutcomeAndRetryAfter() {
        var entity = newEntity();

        entity.fail(TutorInteractionOutcome.QUOTA_REJECTED, "60");

        assertThat(entity.getOutcome()).isEqualTo(TutorInteractionOutcome.QUOTA_REJECTED);
        assertThat(entity.getRetryAfter()).isEqualTo("60");
        assertThat(entity.getFinishedAt()).isNotNull();
        assertThat(entity.pending()).isFalse();
    }

    @Test
    void failSetsOutcomeWithoutRetryAfter() {
        var entity = newEntity();

        entity.fail(TutorInteractionOutcome.ERROR, null);

        assertThat(entity.getOutcome()).isEqualTo(TutorInteractionOutcome.ERROR);
        assertThat(entity.getRetryAfter()).isNull();
    }

    @Test
    void validateReplayAcceptsIdenticalRequest() {
        var entity = newEntity();
        var request = new TutorInteractionRequest(ATTEMPT_ID, LEARNER_ID, "What is recursion?",
                UPSTREAM_KEY, SESSION_ID, CLIENT_REQUEST_ID);

        entity.validateReplay(request);
    }

    private TutorInteractionEntity entityWithSelection(List<String> documentIds) {
        var request = retryWithSelection(documentIds);
        var command = new TutorMessageCommand(ATTEMPT_ID, CHALLENGE_ID, null, LEARNER_ID,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.LOW,
                "What is recursion?", null, null);
        return new TutorInteractionEntity(request, command);
    }

    private TutorInteractionRequest retryWithSelection(List<String> documentIds) {
        return new TutorInteractionRequest(ATTEMPT_ID, LEARNER_ID, "What is recursion?",
                UPSTREAM_KEY, SESSION_ID, CLIENT_REQUEST_ID, null, documentIds, null);
    }

    @Test
    void validateReplayAcceptsTheSameSelectionInAnyOrder() {
        var entity = entityWithSelection(List.of("doc-a", "doc-b"));

        entity.validateReplay(retryWithSelection(List.of("doc-b", "doc-a")));

        assertThat(entity.getDocumentSelectionHash()).hasSize(64).doesNotContain("doc-");
    }

    @Test
    void validateReplayRejectsAnotherSelection() {
        var entity = entityWithSelection(List.of("doc-a"));

        assertThatThrownBy(() -> entity.validateReplay(retryWithSelection(List.of("doc-b"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entity.validateReplay(retryWithSelection(null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateReplayAcceptsNoSelectionAndRejectsAddingOne() {
        var entity = entityWithSelection(null);

        entity.validateReplay(retryWithSelection(null));

        assertThat(entity.getDocumentSelectionHash()).isNull();
        assertThatThrownBy(() -> entity.validateReplay(retryWithSelection(List.of("doc-a"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateReplayRejectsDifferentContent() {
        var entity = newEntity();
        var request = new TutorInteractionRequest(ATTEMPT_ID, LEARNER_ID, "Different question",
                UPSTREAM_KEY, SESSION_ID, CLIENT_REQUEST_ID);

        assertThatThrownBy(() -> entity.validateReplay(request))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateReplayRejectsDifferentAttemptId() {
        var entity = newEntity();
        var request = new TutorInteractionRequest("other-attempt", LEARNER_ID, "What is recursion?",
                UPSTREAM_KEY, SESSION_ID, CLIENT_REQUEST_ID);

        assertThatThrownBy(() -> entity.validateReplay(request))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void replayReturnsMessageWhenResponseExists() {
        var entity = newEntity();
        var response = new TutorMessage("Answer", TutorState.COMPLETED, "conv-1");
        entity.complete(response);

        var replayed = entity.replay();

        assertThat(replayed.message()).isEqualTo("Answer");
        assertThat(replayed.state()).isEqualTo(TutorState.COMPLETED);
        assertThat(replayed.conversationId()).isEqualTo("conv-1");
    }

    @Test
    void replayThrowsUsageLimitWhenQuotaRejected() {
        var entity = newEntity();
        entity.fail(TutorInteractionOutcome.QUOTA_REJECTED, "60");

        assertThatThrownBy(entity::replay)
                .isInstanceOf(TutorUsageLimitReachedException.class);
    }

    @Test
    void replayThrowsServerExceptionWhenReferenceInvalid() {
        var entity = newEntity();
        entity.fail(TutorInteractionOutcome.REFERENCE_INVALID, null);

        assertThatThrownBy(entity::replay)
                .isInstanceOf(TutorServerException.class);
    }

    @Test
    void replayThrowsUnavailableWhenErrorWithoutResponse() {
        var entity = newEntity();
        entity.fail(TutorInteractionOutcome.ERROR, null);

        assertThatThrownBy(entity::replay)
                .isInstanceOf(TutorServiceUnavailableException.class);
    }
}
