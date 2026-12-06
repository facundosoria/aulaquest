package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Builds close-time evidence while the caller holds the owning attempt lock. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize"})
public class TutorEvaluationSnapshotBuilder {
    /** Source of all accepted questions and outcomes. */
    private final TutorInteractionRepository interactions;
    /** Compatibility check only; its completed pairs are never appended twice. */
    private final TutorTranscriptRepository transcripts;
    /** Ask and Agent turns from the evidence store, when wired. */
    private AiAssistantTranscriptBuilder assistantTranscript;

    /**
     * Prepares the additive contract without guessing identities for legacy turns.
     * @param attempt attempt locked by the freeze transaction
     * @return immutable evidence up to the submission timestamp
     */
    public TutorEvaluationSnapshot build(AttemptEntity attempt) {
        Instant cutoff = Objects.requireNonNull(attempt.getSubmissionDatetime(), "Attempt must be frozen");
        List<TutorInteractionEntity> ledger = interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId());
        validateProjection(attempt.getId(), ledger);
        List<TutorInteractionEntity> evidence = ledger.stream()
                .filter(interaction -> !interaction.getCreatedAt().isAfter(cutoff))
                .sorted(Comparator.comparing(TutorInteractionEntity::getCreatedAt)
                        .thenComparing(interaction -> interaction.getId().toString()))
                .toList();
        List<TutorEvaluationSnapshot.Turn> turns = new ArrayList<>();
        for (TutorInteractionEntity interaction : evidence) {
            String outcome = outcomeAt(interaction, cutoff);
            turns.add(new TutorEvaluationSnapshot.Turn(interaction.getId(), turns.size(), "student",
                    interaction.getContext().getContent(), interaction.getCreatedAt(), outcome, null, null, null));
            if (!"unavailable".equals(outcome) && interaction.getResponseMessage() != null
                    && !interaction.getResponseMessage().isBlank()) {
                turns.add(new TutorEvaluationSnapshot.Turn(interaction.getId(), turns.size(), "tutor",
                        interaction.getResponseMessage(), interaction.getFinishedAt(), outcome, null, null, null));
            }
        }
        return new TutorEvaluationSnapshot(attempt.getId(), attempt.getPracticalChallenge().getId(),
                attempt.getCourseCohortId(), attempt.getStudentId(), attempt.getLlmConversationId(),
                withAssistantTurns(attempt.getId(), cutoff, turns));
    }

    /**
     * Wires the Ask and Agent turns of the evidence store. Without it the snapshot only has the tutor turns.
     * @param builder builder of the assistant turns
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAssistantTranscript(AiAssistantTranscriptBuilder builder) {
        this.assistantTranscript = builder;
    }

    private List<TutorEvaluationSnapshot.Turn> withAssistantTurns(String attemptId, Instant cutoff,
            List<TutorEvaluationSnapshot.Turn> tutorTurns) {
        if (assistantTranscript == null) {
            return tutorTurns;
        }
        List<TutorEvaluationSnapshot.Turn> assistant = assistantTranscript.turns(attemptId, cutoff);
        if (assistant.isEmpty()) {
            return tutorTurns;
        }
        List<TutorEvaluationSnapshot.Turn> all = new ArrayList<>(tutorTurns);
        all.addAll(assistant);
        all.sort(Comparator.comparing(TutorEvaluationSnapshot.Turn::at, Comparator.nullsLast(Comparator.naturalOrder())));
        List<TutorEvaluationSnapshot.Turn> numbered = new ArrayList<>();
        for (TutorEvaluationSnapshot.Turn turn : all) {
            numbered.add(new TutorEvaluationSnapshot.Turn(turn.interactionId(), numbered.size(), turn.role(),
                    turn.content(), turn.at(), turn.outcome(), turn.profile(), turn.returnedBlocks(), turn.actions()));
        }
        return numbered;
    }

    private String outcomeAt(TutorInteractionEntity interaction, Instant cutoff) {
        if (interaction.getFinishedAt() == null || interaction.getFinishedAt().isAfter(cutoff)) {
            return "unavailable";
        }
        return switch (interaction.getOutcome()) {
            case COMPLETED -> "completed";
            case BLOCKED -> "blocked";
            default -> "unavailable";
        };
    }

    private void validateProjection(String attemptId, List<TutorInteractionEntity> evidence) {
        List<Message> expected = new ArrayList<>();
        for (TutorInteractionEntity interaction : evidence) {
            if (interaction.getOutcome() == TutorInteractionOutcome.COMPLETED) {
                expected.add(new Message("student", interaction.getContext().getContent()));
                expected.add(new Message("tutor", interaction.getResponseMessage()));
            }
        }
        List<Message> projected = transcripts.findAllByAttemptIdOrderByPositionAsc(attemptId).stream()
                .map(message -> new Message(message.getRole().name().toLowerCase(Locale.ROOT), message.getContent()))
                .toList();
        Comparator<Message> order = Comparator.comparing(Message::role).thenComparing(Message::content);
        if (!expected.stream().sorted(order).toList().equals(projected.stream().sorted(order).toList())) {
            throw new IllegalStateException("Tutor transcript requires reconciliation before snapshot activation");
        }
    }

    /**
     * Projection comparison item.
     * @param role speaker
     * @param content persisted text
     */
    private record Message(String role, String content) {
    }
}
