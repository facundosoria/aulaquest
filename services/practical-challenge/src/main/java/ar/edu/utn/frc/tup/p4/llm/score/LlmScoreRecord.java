package ar.edu.utn.frc.tup.p4.llm.score;

/**
 * Raw score event plus the Kafka metadata required by the platform contract.
 *
 * @param key Kafka aggregate key
 * @param eventId repeated event identifier header
 * @param eventType repeated event type header
 * @param traceparent W3C trace context header
 * @param requestId platform request correlation header
 * @param organizationId optional organization header; absent on events published before it existed
 * @param body raw JSON envelope
 */
@SuppressWarnings("PMD.CommentSize")
public record LlmScoreRecord(String key, String eventId, String eventType,
                             String traceparent, String requestId, String organizationId, String body) {
}
