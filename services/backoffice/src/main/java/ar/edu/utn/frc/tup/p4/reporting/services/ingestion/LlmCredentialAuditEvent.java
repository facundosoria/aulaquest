package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Normalized T07 provider credential audit facts parsed from {@code llm.events}. */
@Value
@Builder
public class LlmCredentialAuditEvent {

    /** Unique event identity from the envelope. */
    private final UUID eventId;

    /** Supported {@code PROVIDER_CREDENTIAL_*} action. */
    private final String eventType;

    /** Owning organization from the envelope. */
    private final UUID organizationId;

    /** UTC instant when the operation occurred. */
    private final Instant occurredAt;

    /** Audited provider credential identifier. */
    private final UUID credentialId;

    /** Acting user identifier, or null when absent. */
    private final String actorId;

    /** Actor kind resolved from the event payload. */
    private final AuditActorKind actorKind;

    /** Stable human-readable resource key. */
    private final String entityKey;

    /** Safe display name at the time of the event. */
    private final String entityLabel;

    /** Optional course cohort identifier for course-scoped credentials. */
    private final UUID courseId;

    /** Bounded request or trace correlation identifier. */
    private final String correlationId;

    /** Allowlisted snapshot before the action, or null. */
    private final Map<String, Object> oldValue;

    /** Allowlisted snapshot after the action, or null. */
    private final Map<String, Object> newValue;

    /** Optional reason supplied for funds movements. */
    private final String reason;
}
