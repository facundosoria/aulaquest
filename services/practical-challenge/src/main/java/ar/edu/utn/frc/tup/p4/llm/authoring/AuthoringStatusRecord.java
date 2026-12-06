package ar.edu.utn.frc.tup.p4.llm.authoring;

/**
 * Raw authoring status event plus the Kafka metadata required by the platform contract.
 *
 * @param key Kafka aggregate key, the durable LLM request id
 * @param eventId repeated event identifier header
 * @param eventType repeated event type header
 * @param traceparent W3C trace context header
 * @param requestId platform request correlation header
 * @param organizationId organization header, matching the envelope
 * @param body raw JSON envelope
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record AuthoringStatusRecord(String key, String eventId, String eventType, String traceparent,
                                    String requestId, String organizationId, String body) {
}
