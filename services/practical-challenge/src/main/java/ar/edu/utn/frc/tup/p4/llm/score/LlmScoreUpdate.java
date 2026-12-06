package ar.edu.utn.frc.tup.p4.llm.score;

import java.time.Instant;
import java.util.UUID;

/**
 * Latest score-domain result ready to cross the Tema 03 boundary.
 *
 * @param eventId idempotency identifier
 * @param eventType accepted calculated, deferred, not-evaluated or retry-exhausted event
 * @param attemptId attempt aggregate
 * @param courseCohortId course cohort
 * @param learnerId learner identifier
 * @param score calculated score, null for every result without a grade
 * @param detailJson opaque LLM payload details
 * @param occurredAt LLM event time
 * @param correlation original Kafka request and trace context
 */
@SuppressWarnings("PMD.CommentSize")
public record LlmScoreUpdate(UUID eventId, String eventType, UUID attemptId,
                             UUID courseCohortId, UUID learnerId, Integer score,
                             String detailJson, Instant occurredAt,
                             ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext.Correlation correlation) {
}
