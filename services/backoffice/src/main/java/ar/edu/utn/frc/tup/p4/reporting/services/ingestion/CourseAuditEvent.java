package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Courses facts, before names and audit persistence are resolved. */
@Value
@Builder
public class CourseAuditEvent {

    /** Source event identity. */
    private final UUID eventId;

    /** Supported course governance action. */
    private final String eventType;

    /** Reported envelope or payload instant, never the parser's clock. */
    private final Instant occurredAt;

    /** Organization reported in the envelope. */
    private final UUID organizationId;

    /** Cohort affected by the action. */
    private final UUID cohortId;

    /** Course base, when reported. */
    private final UUID courseBaseId;

    /** Reported actor UUID string, or null when no author is known. */
    private final String actorId;

    /** Affected professor UUID string, when applicable. */
    private final String professorId;

    /** Assigned professor role, not the actor's role. */
    private final String professorRole;

    /** Reported AI flag, when applicable. */
    private final Boolean aiEnabled;

    /** Optional envelope correlation; Kafka headers are resolved later. */
    private final String correlationId;

    /** Only explicitly reported previous facts, or null. */
    private final Map<String, Object> oldValue;

    /** Only explicitly reported resulting facts, or null. */
    private final Map<String, Object> newValue;

    /** Stable short cohort code for the audit trail. */
    private final String entityKey;
}
