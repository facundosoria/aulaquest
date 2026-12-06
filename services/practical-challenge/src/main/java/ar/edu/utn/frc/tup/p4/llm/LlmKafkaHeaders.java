package ar.edu.utn.frc.tup.p4.llm;

/**
 * Names of the Kafka headers exchanged with llm-service on {@code llm.events}, in one place.
 *
 * <p>{@code contratos-kafka} version 8 moves the JSON body to snake_case but says nothing about
 * headers, and tpi-llm#150 is still open on whether {@code eventId} and {@code eventType} stay as
 * they are or become {@code event_id} and {@code event_type}. Whatever llm-service decides is
 * switched here, for both directions at once. {@code traceparent} and {@code X-Request-Id} are
 * standard correlation headers and do not change.
 */
@SuppressWarnings("PMD.CommentSize")
public final class LlmKafkaHeaders {

    /** Id of the event, repeated outside the body so consumers can filter without parsing. */
    public static final String EVENT_ID = "eventId";

    /** Type of the event, repeated outside the body so consumers can filter without parsing. */
    public static final String EVENT_TYPE = "eventType";

    /** W3C Trace Context of the request that produced the event. */
    public static final String TRACEPARENT = "traceparent";

    /** End-to-end request correlation id. */
    public static final String REQUEST_ID = "X-Request-Id";

    /** Organization that owns the event, as a UUID string; the same name as the envelope field. */
    public static final String ORGANIZATION_ID = "organization_id";

    private LlmKafkaHeaders() {
        // Constants only.
    }
}
