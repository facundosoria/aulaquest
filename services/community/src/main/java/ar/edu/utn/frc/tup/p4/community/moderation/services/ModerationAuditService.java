package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Domain service recording immutable moderation audit entries in moderation_audit_logs.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ModerationAuditService {

    /** Moderation audit log repository. */
    private final ModerationAuditLogJpaRepository repository;

    /** Jackson object mapper for details payload serialization. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs ModerationAuditService with required persistence and serialization dependencies.
     *
     * @param pRepository audit log JPA repository
     * @param pObjectMapper Jackson object mapper
     */
    public ModerationAuditService(final ModerationAuditLogJpaRepository pRepository,
                                  final ObjectMapper pObjectMapper) {
        this.repository = pRepository;
        this.objectMapper = pObjectMapper;
    }

    /**
     * Records an immutable moderation audit log entry within the caller's active transaction.
     *
     * @param entry value object containing audit parameters and before/after values
     * @return persisted moderation audit log entity
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ModerationAuditLogEntity recordAudit(final ModerationAuditEntry entry) {
        validateEntry(entry);

        final String systemRole = resolveSystemRole(entry.user());
        final boolean isDelegation = entry.role() == CommunityRole.STUDENT_MODERATOR;
        final String detailsJson = serializeDetails(entry.before(), entry.after());

        final ModerationAuditLogEntity entity = new ModerationAuditLogEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(entry.cohortId());
        entity.setModeratorUserId(entry.user().userId());
        entity.setModeratorSystemRole(systemRole);
        entity.setCohortModeratorDelegation(isDelegation);
        entity.setAction(entry.action());
        entity.setTargetType(entry.targetType());
        entity.setTargetId(entry.targetId());
        entity.setReason(entry.reason().trim());
        entity.setDetails(detailsJson);
        entity.setCreatedAt(Instant.now());

        return repository.save(entity);
    }

    /**
     * Reads back the state captured by the most recent HIDE_CONTENT entry of a
     * target, which is the state a RESTORE has to return the content to. When
     * the target has no hide audit or its details cannot be parsed, the default
     * status is returned, so restoring content never fails because of audit data.
     *
     * @param targetType target entity type (e.g. POST)
     * @param targetId target entity unique identifier
     * @param defaultStatus status to fall back to when nothing was audited
     * @return the status recorded before the target was hidden
     */
    public String previousStatusBeforeHide(final String targetType, final UUID targetId,
                                           final String defaultStatus) {
        return previousStatusBefore(targetType, targetId,
                ModerationAuditLogEntity.ACTION_HIDE_CONTENT, defaultStatus);
    }

    /**
     * Reads back the state captured by the most recent entry of the given action
     * on a target, which is the state the reverse action has to return it to.
     * When nothing was audited or the details cannot be parsed, the default
     * status is returned, so undoing an action never fails because of audit data.
     *
     * @param targetType target entity type (e.g. POST)
     * @param targetId target entity unique identifier
     * @param action audit action whose captured state is read
     * @param defaultStatus status to fall back to when nothing was audited
     * @return the status recorded before the action was applied
     */
    public String previousStatusBefore(final String targetType, final UUID targetId,
                                       final String action, final String defaultStatus) {
        final ModerationAuditLogEntity lastHide = repository
                .findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
                        targetType, targetId, action);
        if (lastHide == null || lastHide.getDetails() == null || lastHide.getDetails().isBlank()) {
            return defaultStatus;
        }
        try {
            final Map<String, Object> details = objectMapper.readValue(
                    lastHide.getDetails(), new TypeReference<>() { });
            final Object before = details.get("before");
            if (before instanceof Map<?, ?> beforeMap && beforeMap.get("status") instanceof String status) {
                return status;
            }
        } catch (JsonProcessingException e) {
            return defaultStatus;
        }
        return defaultStatus;
    }

    private void validateEntry(final ModerationAuditEntry entry) {
        if (entry == null) {
            throw CommunityException.validationFailed("Audit entry must not be null");
        }
        if (entry.cohortId() == null) {
            throw CommunityException.validationFailed("cohort_id must not be null");
        }
        if (entry.user() == null || entry.user().userId() == null) {
            throw CommunityException.validationFailed("user identity must not be null");
        }
        if (entry.role() == null) {
            throw CommunityException.validationFailed("community role must not be null");
        }
        if (entry.action() == null || entry.action().isBlank()) {
            throw CommunityException.validationFailed("action must not be blank");
        }
        if (entry.targetType() == null || entry.targetType().isBlank()) {
            throw CommunityException.validationFailed("target_type must not be blank");
        }
        if (entry.targetId() == null) {
            throw CommunityException.validationFailed("target_id must not be null");
        }
        if (entry.reason() == null || entry.reason().isBlank()) {
            throw CommunityException.validationFailed("reason es obligatorio para editar contenido ajeno");
        }
    }

    private String resolveSystemRole(final UserIdentity user) {
        if (user.hasRole("ADMIN")) {
            return "ADMIN";
        }
        if (user.hasRole("GESTOR")) {
            return "GESTOR";
        }
        if (user.hasRole("PROFESSOR")) {
            return "PROFESSOR";
        }
        if (user.hasRole("PROFESSOR_READ_ONLY")) {
            return "PROFESSOR_READ_ONLY";
        }
        return "STUDENT";
    }

    private String serializeDetails(final Object before, final Object after) {
        final Map<String, Object> detailsMap = new LinkedHashMap<>();
        detailsMap.put("before", before);
        detailsMap.put("after", after);
        try {
            return objectMapper.writeValueAsString(detailsMap);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize moderation details to JSON", e);
        }
    }
}
