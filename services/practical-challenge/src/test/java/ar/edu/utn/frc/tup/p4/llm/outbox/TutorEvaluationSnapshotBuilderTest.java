package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptMessageEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TutorEvaluationSnapshotBuilderTest {
    private static final String ATTEMPT = "attempt";
    private static final Instant CLOSED = Instant.parse("2026-10-09T12:00:00Z");
    @Mock private TutorInteractionRepository interactions;
    @Mock private TutorTranscriptRepository transcripts;
    private TutorEvaluationSnapshotBuilder builder;
    private AttemptEntity attempt;

    @BeforeEach
    void setup() {
        builder = new TutorEvaluationSnapshotBuilder(interactions, transcripts);
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId("student").courseCohortId("cohort")
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").build())
                .llmConversationId("conversation").submissionDatetime(CLOSED).build();
    }

    @Test
    void usesLedgerOnceAndKeepsCompletedAndBlockedProviderMessages() throws Exception {
        TutorInteractionEntity completed = interaction(1, CLOSED.minusSeconds(4));
        finish(completed, TutorState.COMPLETED, CLOSED.minusSeconds(3));
        TutorInteractionEntity blocked = interaction(2, CLOSED.minusSeconds(2));
        finish(blocked, TutorState.BLOCKED, CLOSED.minusSeconds(1));
        when(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(ATTEMPT))
                .thenReturn(List.of(blocked, completed));
        when(transcripts.findAllByAttemptIdOrderByPositionAsc(ATTEMPT)).thenReturn(projection(completed));

        TutorEvaluationSnapshot snapshot = builder.build(attempt);

        assertThat(snapshot.transcript()).extracting(TutorEvaluationSnapshot.Turn::role)
                .containsExactly("student", "tutor", "student", "tutor");
        assertThat(snapshot.transcript()).extracting(TutorEvaluationSnapshot.Turn::position)
                .containsExactly(0L, 1L, 2L, 3L);
        assertThat(snapshot.transcript()).extracting(TutorEvaluationSnapshot.Turn::outcome)
                .containsExactly("completed", "completed", "blocked", "blocked");
        assertThat(snapshot.transcript().get(0).interactionId()).isEqualTo(completed.getId());
        assertThat(snapshot.transcript().get(1).at()).isEqualTo(completed.getFinishedAt());
        var json = JsonMapper.builder().addModule(new JavaTimeModule()).build().valueToTree(snapshot);
        assertThat(json.fieldNames()).toIterable().containsExactlyInAnyOrder("attempt_id", "challenge_id",
                "course_cohort_id", "learner_id", "conversation_id", "transcript");
        assertThat(json.path("transcript").get(0).fieldNames()).toIterable().containsExactlyInAnyOrder(
                "interaction_id", "position", "role", "content", "at", "outcome");
        assertThat(json.toString()).doesNotContain("PRIVATE_REFERENCE", "sessionId", "clientRequestId",
                "expectedSolution", "retryAfter", "riskLevel");
    }

    @ParameterizedTest
    @EnumSource(value = TutorInteractionOutcome.class, names = {"UNAVAILABLE", "TIMED_OUT", "QUOTA_REJECTED",
            "INVALID_RESPONSE", "REFERENCE_INVALID", "ERROR", "BLOCKED"})
    void keepsFailedQuestionWithoutInventingAnAnswer(TutorInteractionOutcome outcome) {
        TutorInteractionEntity interaction = interaction(1, CLOSED.minusSeconds(2));
        interaction.fail(outcome, "120");
        ReflectionTestUtils.setField(interaction, "finishedAt", CLOSED.minusSeconds(1));
        when(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(ATTEMPT)).thenReturn(List.of(interaction));

        var turns = builder.build(attempt).transcript();

        assertThat(turns).hasSize(1);
        assertThat(turns.getFirst().content()).isEqualTo("Question 1");
        assertThat(turns.getFirst().outcome()).isEqualTo(outcome == TutorInteractionOutcome.BLOCKED
                ? "blocked" : "unavailable");
        assertThat(turns.getFirst().role()).isEqualTo("student");
    }

    @Test
    void cutoffExcludesLateQuestionsAndLateAnswersAndLeavesPendingLedgerUntouched() {
        TutorInteractionEntity pending = interaction(1, CLOSED.minusSeconds(3));
        TutorInteractionEntity lateAnswer = interaction(2, CLOSED.minusSeconds(2));
        finish(lateAnswer, TutorState.COMPLETED, CLOSED.plusSeconds(1));
        TutorInteractionEntity lateQuestion = interaction(3, CLOSED.plusSeconds(1));
        when(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(ATTEMPT))
                .thenReturn(List.of(lateQuestion, lateAnswer, pending));
        when(transcripts.findAllByAttemptIdOrderByPositionAsc(ATTEMPT)).thenReturn(projection(lateAnswer));

        TutorEvaluationSnapshot snapshot = builder.build(attempt);

        assertThat(snapshot.transcript()).extracting(TutorEvaluationSnapshot.Turn::content)
                .containsExactly("Question 1", "Question 2");
        assertThat(snapshot.transcript()).extracting(TutorEvaluationSnapshot.Turn::outcome)
                .containsOnly("unavailable");
        assertThat(pending.pending()).isTrue();
        finish(pending, TutorState.COMPLETED, CLOSED.plusSeconds(2));
        assertThat(snapshot.transcript()).hasSize(2);
    }

    @Test
    void equalTimestampsUseStableInteractionIdentityAndRepeatedTextIsNotDeduplicated() {
        TutorInteractionEntity second = interaction(2, CLOSED);
        TutorInteractionEntity first = interaction(1, CLOSED);
        ReflectionTestUtils.setField(second.getContext(), "content", "Repeated question");
        ReflectionTestUtils.setField(first.getContext(), "content", "Repeated question");
        when(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(ATTEMPT)).thenReturn(List.of(second, first));
        var snapshot = builder.build(attempt);
        assertThat(snapshot.transcript()).extracting(TutorEvaluationSnapshot.Turn::interactionId)
                .containsExactly(first.getId(), second.getId());
        assertThat(snapshot.transcript()).extracting(TutorEvaluationSnapshot.Turn::content)
                .containsExactly("Repeated question", "Repeated question");
        assertThat(builder.build(attempt)).isEqualTo(snapshot);
    }

    @Test
    void unavailableProviderNoticeIsNotSerializedAsATutorAnswer() {
        TutorInteractionEntity unavailable = interaction(1, CLOSED.minusSeconds(2));
        finish(unavailable, TutorState.UNAVAILABLE, CLOSED.minusSeconds(1));
        when(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(ATTEMPT)).thenReturn(List.of(unavailable));
        assertThat(builder.build(attempt).transcript()).singleElement().satisfies(turn -> {
            assertThat(turn.role()).isEqualTo("student");
            assertThat(turn.outcome()).isEqualTo("unavailable");
        });
    }

    @Test
    void refusesToSilentlyDropLegacyTranscriptWithNoLedgerIdentity() {
        when(transcripts.findAllByAttemptIdOrderByPositionAsc(ATTEMPT)).thenReturn(List.of(
                TutorTranscriptMessageEntity.builder().role(TutorTranscriptRole.STUDENT)
                        .content("Legacy question").createdAt(CLOSED).build()));
        assertThatThrownBy(() -> builder.build(attempt)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reconciliation");
    }

    @Test
    void representsNoChatAsEmptyWithoutInventingAConversationOrScore() {
        attempt = AttemptEntity.builder().id(ATTEMPT).submissionDatetime(CLOSED)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").build()).build();
        var snapshot = builder.build(attempt);
        assertThat(snapshot.transcript()).isEmpty();
        assertThat(snapshot.conversationId()).isNull();
    }

    @Test
    void snapshotDefensivelyCopiesItsTurnsAndRequiresAFrozenAttempt() {
        List<TutorEvaluationSnapshot.Turn> turns = new ArrayList<>();
        var snapshot = new TutorEvaluationSnapshot(ATTEMPT, "challenge", null, null, null, turns);
        turns.add(new TutorEvaluationSnapshot.Turn(UUID.randomUUID(), 0, "student", "question", CLOSED, "unavailable", null, null, null));
        assertThat(snapshot.transcript()).isEmpty();
        assertThatThrownBy(() -> snapshot.transcript().add(turns.getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> builder.build(AttemptEntity.builder().id(ATTEMPT).build()))
                .isInstanceOf(NullPointerException.class).hasMessage("Attempt must be frozen");
    }

    private TutorInteractionEntity interaction(int number, Instant createdAt) {
        UUID key = new UUID(0, number);
        String content = "Question " + number;
        var request = new TutorInteractionRequest(ATTEMPT, "student", content, key, UUID.randomUUID(), UUID.randomUUID());
        var command = new TutorMessageCommand(ATTEMPT, "challenge", "cohort", "student",
                ChallengeType.CODE_COMPLETION, TutorRiskLevel.HIGH, content, null, "PRIVATE_REFERENCE");
        var interaction = new TutorInteractionEntity(request, command);
        ReflectionTestUtils.setField(interaction, "createdAt", createdAt);
        return interaction;
    }

    private void finish(TutorInteractionEntity interaction, TutorState state, Instant finishedAt) {
        interaction.complete(new TutorMessage("Provider reply", state, "conversation"));
        ReflectionTestUtils.setField(interaction, "finishedAt", finishedAt);
    }

    private List<TutorTranscriptMessageEntity> projection(TutorInteractionEntity interaction) {
        return List.of(TutorTranscriptMessageEntity.builder().role(TutorTranscriptRole.STUDENT)
                        .content(interaction.getContext().getContent()).createdAt(interaction.getFinishedAt()).build(),
                TutorTranscriptMessageEntity.builder().role(TutorTranscriptRole.TUTOR)
                        .content(interaction.getResponseMessage()).createdAt(interaction.getFinishedAt()).build());
    }
}
