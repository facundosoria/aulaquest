package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Append-only organization audit entry, persisted with the audited action. */
@Entity
@Table(name = "audit_entry", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
public class AuditEntry {

    /** Event and entity type length. */
    private static final int TYPE_LENGTH = 64;

    /** Identifier length. */
    private static final int IDENTIFIER_LENGTH = 100;

    /** Historical display name length. */
    private static final int DISPLAY_NAME_LENGTH = 200;

    /** Gateway role length. */
    private static final int ROLE_LENGTH = 20;

    /** Actor kind length. */
    private static final int KIND_LENGTH = 10;

    /** Source service length. */
    private static final int SOURCE_LENGTH = 50;

    /** Technical identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    /** Owning organization. */
    @Column(name = "organization_id", updatable = false, nullable = false)
    private UUID organizationId;

    /** UTC instant of the audited action. */
    @Column(name = "occurred_at", updatable = false, nullable = false)
    private Instant occurredAt;

    /** SCREAMING_SNAKE_CASE event name. */
    @Column(name = "event_type", updatable = false, nullable = false, length = TYPE_LENGTH)
    private String eventType;

    /** SCREAMING_SNAKE_CASE entity name. */
    @Column(name = "entity_type", updatable = false, nullable = false, length = TYPE_LENGTH)
    private String entityType;

    /** Stable identifier of the audited entity. */
    @Column(name = "entity_key", updatable = false, nullable = false, length = IDENTIFIER_LENGTH)
    private String entityKey;

    /** Entity name at the time of the action. */
    @Column(name = "entity_label", updatable = false, nullable = false, length = DISPLAY_NAME_LENGTH)
    private String entityLabel;

    /** Identifier of the acting principal. */
    @Column(name = "actor_id", updatable = false, length = IDENTIFIER_LENGTH)
    private String actorId;

    /** Actor name at the time of the action. */
    @Column(name = "actor_name", updatable = false, length = DISPLAY_NAME_LENGTH)
    private String actorName;

    /** Gateway role of the actor. */
    @Column(name = "actor_role", updatable = false, length = ROLE_LENGTH)
    private String actorRole;

    /** Person, service or system origin. */
    @Column(name = "actor_kind", updatable = false, nullable = false, length = KIND_LENGTH)
    private String actorKind;

    /** Plain snapshot before the action. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "old_value", updatable = false)
    private Object oldValue;

    /** Plain snapshot after the action. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "new_value", updatable = false)
    private Object newValue;

    /** Reason supplied for the action. */
    @Column(name = "reason", updatable = false, columnDefinition = "TEXT")
    private String reason;

    /** Optional course associated with the action. */
    @Column(name = "course_id", updatable = false)
    private UUID courseId;

    /** Request or trace identifier. */
    @Column(name = "correlation_id", updatable = false, length = IDENTIFIER_LENGTH)
    private String correlationId;

    /** Originating service. */
    @Column(name = "source", updatable = false, nullable = false, length = SOURCE_LENGTH)
    private String source;

    /** Optional event identifier for ingestion deduplication. */
    @Column(name = "source_event_id", updatable = false, length = IDENTIFIER_LENGTH)
    private String sourceEventId;
}
