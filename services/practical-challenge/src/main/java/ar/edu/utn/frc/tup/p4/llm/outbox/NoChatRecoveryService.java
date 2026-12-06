package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.llm.score.LlmNoChatTerminal;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Derives a terminal result in an independent transaction after closure commits. */
@Service
@RequiredArgsConstructor
public class NoChatRecoveryService {
    /** Committed closure events. */
    private final LlmOutboxRepository outbox;
    /** Attempts and their shared transition lock. */
    private final AttemptJpaRepository attempts;
    /** Tutor activity lookup. */
    private final TutorTranscriptRepository transcripts;
    /** Frozen evidence policy. */
    private final TutorEvaluationDeliveryPolicy policy;
    /** Terminal result writer. */
    private final LlmNoChatTerminal terminal;

    /**
     * Checks committed evidence and applies a result under the attempt lock.
     * @param eventId committed close event
     */
    @Transactional
    public void recover(UUID eventId) {
        var event = outbox.findById(eventId).orElse(null);
        if (event == null || !AttemptClosedOutboxService.EVENT_TYPE.equals(event.getEventType())
                || !policy.noChat(event.getEventBody())) {
            return;
        }
        var attempt = attempts.findByIdForUpdate(event.getAggregateId()).orElse(null);
        if (attempt == null || attempt.getSubmissionDatetime() == null
                || !event.getOrganizationId().equals(attempt.getOrganizationId())
                || transcripts.existsByAttemptIdAndCreatedAtLessThanEqual(
                        attempt.getId(), attempt.getSubmissionDatetime())) {
            return;
        }
        terminal.derive(attempt, new KafkaCorrelationContext.Correlation(event.getTraceparent(), event.getRequestId()));
    }
}
