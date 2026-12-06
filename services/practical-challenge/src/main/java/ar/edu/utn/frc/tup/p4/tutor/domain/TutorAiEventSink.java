package ar.edu.utn.frc.tup.p4.tutor.domain;

import tools.jackson.databind.node.ObjectNode;

import java.util.UUID;

/**
 * Where the tutor appends its attested AI events (CON-106) to the SERVER stream of
 * the assessment session. The real record is the PostgreSQL event store; the dev
 * profile keeps the events in memory. Payloads never hold a token or any other
 * secret.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TutorAiEventSink {

    /**
     * Appends one AI event of a session.
     * @param sessionId the assessment session the event belongs to
     * @param type the event type: {@code AI_REQUEST}, {@code AI_RESPONSE}
     *        or {@code AI_REJECTED}
     * @param payload the CON-106 payload
     */
    void append(UUID sessionId, String type, ObjectNode payload);

    /**
     * Appends one AI event of a session with an explicit payload schema version
     * ({@code AI_REQUEST} and {@code AI_RESPONSE} are version 2 since the levelled assistance).
     * The default ignores the version, which is what an in-memory sink needs.
     * @param sessionId the assessment session the event belongs to
     * @param type the event type
     * @param typeVersion the payload schema version
     * @param payload the payload
     */
    default void append(UUID sessionId, String type, int typeVersion, ObjectNode payload) {
        append(sessionId, type, payload);
    }
}
