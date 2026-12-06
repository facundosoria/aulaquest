package ar.edu.utn.frc.tup.p4.administration.services.audit;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.UUID;

/** Internal write contract; defaults are resolved by the recorder. */
@Value
@Builder
public class AuditRecord {

    /** Owning organization. */
    private final UUID organizationId;

    /** UTC instant of the audited action. */
    private final Instant occurredAt;

    /** SCREAMING_SNAKE_CASE event name. */
    private final String eventType;

    /** SCREAMING_SNAKE_CASE entity name. */
    private final String entityType;

    /** Stable identifier of the audited entity. */
    private final String entityKey;

    /** Entity name at the time of the action. */
    private final String entityLabel;

    /** Identifier of the acting principal. */
    private final String actorId;

    /** Actor name at the time of the action. */
    private final String actorName;

    /** Gateway role of the actor. */
    private final String actorRole;

    /** Person, service or system origin. */
    private final AuditActorKind actorKind;

    /** Plain snapshot before the action. */
    private final Object oldValue;

    /** Plain snapshot after the action. */
    private final Object newValue;

    /** Reason supplied for the action. */
    private final String reason;

    /** Optional course associated with the action. */
    private final UUID courseId;

    /** Request or trace identifier. */
    private final String correlationId;

    /** Originating service. */
    private final String source;

    /** Optional event identifier for ingestion deduplication. */
    private final String sourceEventId;
}
