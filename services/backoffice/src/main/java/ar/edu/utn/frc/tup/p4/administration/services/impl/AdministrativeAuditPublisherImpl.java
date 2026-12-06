package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditProperties;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Writes administrative audit events to the outbox (S2 2.3). The shared
 * DomainEventOutbox wraps them in the six-field envelope with eventVersion.
 */
@Service
public class AdministrativeAuditPublisherImpl implements AdministrativeAuditPublisher {

    /** Written instead of the value of a sensitive key. */
    public static final String MASK = AuditSnapshotSanitizer.MASK;

    /** SCREAMING_SNAKE_CASE: words of A-Z/0-9 joined by single underscores. */
    private static final Pattern ACTION_FORMAT = Pattern.compile("^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$");

    /** Roles of the API Gateway contract v3, persons and services. */
    private static final Set<String> GATEWAY_ROLES = Set.of("ADMIN", "GESTOR", "PROFESSOR", "STUDENT", "MS");

    /** Shared transactional outbox of the Backoffice. */
    private final DomainEventOutbox domainEventOutbox;

    /** Shared masking policy for audit snapshots. */
    private final AuditSnapshotSanitizer sanitizer;

    /** Kafka topic of the audit stream. */
    private final String auditTopic;

    /** Receives the outbox, typed audit settings and shared snapshot policy.
     * @param outbox shared transactional outbox
     * @param auditProperties settings of app.audit, with the topic
     * @param snapshotSanitizer shared masking policy
     */
    public AdministrativeAuditPublisherImpl(DomainEventOutbox outbox, AuditProperties auditProperties,
                                            AuditSnapshotSanitizer snapshotSanitizer) {
        this.domainEventOutbox = outbox;
        this.auditTopic = auditProperties.resolvedTopic();
        this.sanitizer = snapshotSanitizer;
    }

    /** Requires the caller's read-write transaction, like DomainEventOutbox.
     * @param event action, target, targetKey, actorId and actorRole required
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(AdministrativeAuditEventDto event) {
        publish(event, null);
    }

    /** Publishes an audit event with an optional organization envelope. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(AdministrativeAuditEventDto event, UUID organizationId) {
        validate(event);
        // MANDATORY also joins a read-only transaction, whose flush mode is
        // MANUAL: the outbox INSERT would be dropped without any error.
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("The audit event cannot be written inside a read-only transaction");
        }
        AdministrativeAuditEventDto payload = AdministrativeAuditEventDto.builder()
                .action(event.getAction())
                .target(event.getTarget())
                .targetKey(event.getTargetKey())
                .oldValue(event.getOldValue() == null ? null
                        : sanitizer.sanitizeMap(event.getOldValue(), "oldValue", event.getTargetKey()))
                .newValue(event.getNewValue() == null ? null
                        : sanitizer.sanitizeMap(event.getNewValue(), "newValue", event.getTargetKey()))
                .actorId(event.getActorId())
                .actorRole(event.getActorRole())
                .build();
        // The actor is the partition key, as in the PARAMETER_CHANGED audit
        // event: the actions of one actor keep their order in the stream.
        domainEventOutbox.append(OutboxEventRequestDto.builder()
                .aggregateType(payload.getTarget())
                .aggregateId(payload.getTargetKey())
                .partitionKey(payload.getActorId())
                .eventType(payload.getAction())
                .payload(payload)
                .topic(auditTopic)
                .organizationId(organizationId)
                .build());
    }

    /**
     * Rejects an event that cannot be routed or understood by T01.
     *
     * @param event audit event to check
     */
    private void validate(AdministrativeAuditEventDto event) {
        if (event == null) {
            throw new IllegalArgumentException("The audit event must not be null");
        }
        requireText(event.getAction(), "action");
        requireText(event.getTarget(), "target");
        requireText(event.getTargetKey(), "targetKey");
        requireText(event.getActorId(), "actorId");
        requireText(event.getActorRole(), "actorRole");
        if (!ACTION_FORMAT.matcher(event.getAction()).matches()) {
            throw new IllegalArgumentException("The audit action must be in SCREAMING_SNAKE_CASE");
        }
        if (!GATEWAY_ROLES.contains(event.getActorRole())) {
            throw new IllegalArgumentException(
                    "The audit actorRole must be one of ADMIN, GESTOR, PROFESSOR, STUDENT or MS");
        }
    }

    /** Fails when a mandatory field is null or blank.
     * @param value field value
     * @param field field name for the message
     */
    private void requireText(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException("The audit event " + field + " must not be blank");
        }
    }

}
