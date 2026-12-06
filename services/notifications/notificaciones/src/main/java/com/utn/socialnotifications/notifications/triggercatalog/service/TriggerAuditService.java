package com.utn.socialnotifications.notifications.triggercatalog.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerAudit;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import com.utn.socialnotifications.notifications.triggercatalog.repository.TriggerAuditRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records catalog mutations into the append-only audit trail.
 *
 * <p>Mandatory transaction: the audit row is written in the SAME transaction
 * as the catalog mutation, so a failed mutation rolls the audit back with it.
 */
@Service
public class TriggerAuditService {

    /** Append-only audit persistence. */
    private final TriggerAuditRepository repository;

    /** JSON serializer for entity snapshots. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the audit service.
     *
     * @param auditRepository append-only audit persistence.
     * @param jsonMapper JSON serializer for entity snapshots.
     */
    public TriggerAuditService(final TriggerAuditRepository auditRepository,
                               final ObjectMapper jsonMapper) {
        this.repository = auditRepository;
        this.objectMapper = jsonMapper;
    }

    /**
     * Records the creation of a catalog entry: no previous snapshot, the new
     * state serialized as JSON.
     *
     * @param trigger the created catalog entry.
     * @param adminId gateway subject id of the creating admin.
     * @param reason non-blank justification for the mutation.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordCreate(final TriggerCatalog trigger, final String adminId, final String reason) {
        requireNonBlank(reason);
        repository.save(new TriggerAudit(
                trigger.getTriggerId(),
                TriggerAudit.ACTION_CREATE,
                adminId,
                reason,
                null,
                snapshot(trigger),
                Instant.now()
        ));
    }

    /**
     * Records the update of a catalog entry, with both snapshots as JSON.
     *
     * @param previous the catalog entry before the mutation.
     * @param updated the catalog entry after the mutation.
     * @param adminId gateway subject id of the updating admin.
     * @param reason non-blank justification for the mutation.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordUpdate(final TriggerCatalog previous,
                             final TriggerCatalog updated,
                             final String adminId,
                             final String reason) {
        requireNonBlank(reason);
        repository.save(new TriggerAudit(
                updated.getTriggerId(),
                TriggerAudit.ACTION_UPDATE,
                adminId,
                reason,
                snapshot(previous),
                snapshot(updated),
                Instant.now()
        ));
    }

    private void requireNonBlank(final String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Audit reason must not be blank");
        }
    }

    private String snapshot(final TriggerCatalog trigger) {
        try {
            return objectMapper.writeValueAsString(trigger);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize trigger snapshot", exception);
        }
    }
}
