package com.utn.socialnotifications.notifications.category.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.category.model.NotificationCategory;
import com.utn.socialnotifications.notifications.category.model.NotificationCategoryAudit;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryAuditRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes one audit row per catalog change, inside the transaction of the change.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class CategoryAuditRecorder {

    /** Audit persistence. */
    private final NotificationCategoryAuditRepository repository;

    /** Serializes the before and after state. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the recorder.
     *
     * @param auditRepository audit persistence.
     * @param jsonMapper JSON serializer.
     */
    public CategoryAuditRecorder(final NotificationCategoryAuditRepository auditRepository,
                                 final ObjectMapper jsonMapper) {
        this.repository = auditRepository;
        this.objectMapper = jsonMapper;
    }

    /**
     * Records a category change.
     *
     * @param action audit action.
     * @param change category state before and after.
     * @param adminId admin subject id.
     * @param reason reason the admin gave.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordCategory(final String action, final CategoryChange change,
                               final String adminId, final String reason) {
        String key = change.after() != null ? change.after().code() : change.before().code();
        repository.save(new NotificationCategoryAudit(NotificationCategoryAudit.KIND_CATEGORY, key, action,
                adminId, reason, new NotificationCategoryAudit.Snapshots(json(change.before()), json(change.after())),
                Instant.now()));
    }

    /**
     * Records a type mapping change.
     *
     * @param action audit action.
     * @param change mapping state before and after.
     * @param adminId admin subject id.
     * @param reason reason the admin gave.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordMapping(final String action, final MappingChange change,
                              final String adminId, final String reason) {
        String key = change.after() != null ? change.after().notificationType() : change.before().notificationType();
        repository.save(new NotificationCategoryAudit(NotificationCategoryAudit.KIND_TYPE_MAPPING, key, action,
                adminId, reason, new NotificationCategoryAudit.Snapshots(json(change.before()), json(change.after())),
                Instant.now()));
    }

    private String json(final Object state) {
        if (state == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(state);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize category audit snapshot", exception);
        }
    }

    /**
     * Audited state of a category.
     *
     * @param code category code.
     * @param defaultLabel fallback label.
     * @param sortOrder position in the filter list.
     * @param active active flag.
     * @param systemDefined system flag.
     */
    public record CategoryState(String code, String defaultLabel, int sortOrder, boolean active,
                                boolean systemDefined) {

        /**
         * Copies the audited columns of a category.
         *
         * @param category category row.
         * @return its state.
         */
        public static CategoryState of(final NotificationCategory category) {
            return new CategoryState(category.getCode(), category.getDefaultLabel(), category.getSortOrder(),
                    category.isActive(), category.isSystemDefined());
        }
    }

    /**
     * Audited state of a type mapping.
     *
     * @param notificationType notification type.
     * @param categoryCode category code.
     */
    public record MappingState(String notificationType, String categoryCode) {

        /**
         * Copies the audited columns of a mapping.
         *
         * @param mapping mapping row.
         * @return its state.
         */
        public static MappingState of(final NotificationTypeCategory mapping) {
            return new MappingState(mapping.getNotificationType(), mapping.getCategoryCode());
        }
    }

    /**
     * Category state before and after a change; one side is {@code null} on create or delete.
     *
     * @param before state before.
     * @param after state after.
     */
    public record CategoryChange(CategoryState before, CategoryState after) {
    }

    /**
     * Mapping state before and after a change; one side is {@code null} on create or delete.
     *
     * @param before state before.
     * @param after state after.
     */
    public record MappingChange(MappingState before, MappingState after) {
    }
}
