package com.utn.socialnotifications.notifications.templates.repository;

import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * JPA row of {@code notification_templates}, created by migration V3.
 * Collections are stored as JSON text; the domain object is rebuilt by
 * {@link NotificationTemplateMapper}, so the domain never sees this class.
 */
@Entity
@Table(name = "notification_templates")
@IdClass(NotificationTemplateId.class)
@SuppressWarnings("PMD.CommentSize")
public class NotificationTemplateEntity {

    /** Column length of template_id, event_type and updated_by_admin_id. */
    private static final int IDENTIFIER_LENGTH = 100;

    /** Column length of title_template. */
    private static final int TITLE_LENGTH = 120;

    /** Column length of body_template. */
    private static final int BODY_LENGTH = 500;

    /** Column length of status. */
    private static final int STATUS_LENGTH = 20;

    /** Template identifier (first half of the primary key). */
    @Id
    @Column(name = "template_id", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String templateId;

    /** Version number (second half of the primary key). */
    @Id
    @Column(name = "version", nullable = false, updatable = false)
    private Integer version;

    /** Event type this template answers to. */
    @Column(name = "event_type", nullable = false, length = IDENTIFIER_LENGTH)
    private String eventType;

    /** Title text with placeholders. */
    @Column(name = "title_template", nullable = false, length = TITLE_LENGTH)
    private String titleTemplate;

    /** Body text with placeholders. */
    @Column(name = "body_template", nullable = false, length = BODY_LENGTH)
    private String bodyTemplate;

    /** JSON array of required variable names. */
    @Column(name = "required_variables", nullable = false, columnDefinition = "TEXT")
    private String requiredVariablesJson;

    /** JSON object of variable name to fallback text. */
    @Column(name = "fallback_values", nullable = false, columnDefinition = "TEXT")
    private String fallbackValuesJson;

    /** JSON object of variable name to type (G02-T06). */
    @Column(name = "variable_types", nullable = false, columnDefinition = "TEXT")
    private String variableTypesJson;

    /** Lifecycle status, stored by name. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private TemplateStatus status;

    /** Admin who last edited the row. */
    @Column(name = "updated_by_admin_id", nullable = false, length = IDENTIFIER_LENGTH)
    private String updatedByAdminId;

    /** Timestamp of the last edition. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Required by JPA. */
    protected NotificationTemplateEntity() {
        // Required by JPA.
    }

    /**
     * Creates a fully populated row. Only the mapper should call this.
     *
     * @param key composite key (template_id, version).
     * @param content textual columns: event type, title, body.
     * @param variablesJson JSON columns: required variables, fallbacks, types.
     * @param statusValue lifecycle status.
     * @param audit audit columns: admin identifier and timestamp.
     */
    NotificationTemplateEntity(final NotificationTemplateId key, final Content content,
                               final VariablesJson variablesJson, final TemplateStatus statusValue,
                               final Audit audit) {
        this.templateId = key.getTemplateId();
        this.version = key.getVersion();
        this.eventType = content.eventType();
        this.titleTemplate = content.titleTemplate();
        this.bodyTemplate = content.bodyTemplate();
        this.requiredVariablesJson = variablesJson.requiredVariables();
        this.fallbackValuesJson = variablesJson.fallbackValues();
        this.variableTypesJson = variablesJson.variableTypes();
        this.status = statusValue;
        this.updatedByAdminId = audit.updatedByAdminId();
        this.updatedAt = audit.updatedAt();
    }

    /**
     * Textual columns of a row.
     *
     * @param eventType event type identifier.
     * @param titleTemplate title text.
     * @param bodyTemplate body text.
     */
    record Content(String eventType, String titleTemplate, String bodyTemplate) {
    }

    /**
     * JSON columns of a row.
     *
     * @param requiredVariables JSON array.
     * @param fallbackValues JSON object.
     * @param variableTypes JSON object.
     */
    record VariablesJson(String requiredVariables, String fallbackValues, String variableTypes) {
    }

    /**
     * Audit columns of a row.
     *
     * @param updatedByAdminId editing admin.
     * @param updatedAt edition timestamp.
     */
    record Audit(String updatedByAdminId, Instant updatedAt) {
    }

    /**
     * Returns the template identifier.
     *
     * @return template identifier.
     */
    public String getTemplateId() {
        return templateId;
    }

    /**
     * Returns the version number.
     *
     * @return version number.
     */
    public Integer getVersion() {
        return version;
    }

    /**
     * Returns the event type.
     *
     * @return event type identifier.
     */
    public String getEventType() {
        return eventType;
    }

    /**
     * Returns the title template.
     *
     * @return title text with placeholders.
     */
    public String getTitleTemplate() {
        return titleTemplate;
    }

    /**
     * Returns the body template.
     *
     * @return body text with placeholders.
     */
    public String getBodyTemplate() {
        return bodyTemplate;
    }

    /**
     * Returns the required variables column.
     *
     * @return JSON array of names.
     */
    public String getRequiredVariablesJson() {
        return requiredVariablesJson;
    }

    /**
     * Returns the fallback values column.
     *
     * @return JSON object name to text.
     */
    public String getFallbackValuesJson() {
        return fallbackValuesJson;
    }

    /**
     * Returns the variable types column.
     *
     * @return JSON object name to type; null on rows written before G02-T06.
     */
    public String getVariableTypesJson() {
        return variableTypesJson;
    }

    /**
     * Returns the status.
     *
     * @return lifecycle status.
     */
    public TemplateStatus getStatus() {
        return status;
    }

    /**
     * Returns the editing admin.
     *
     * @return admin identifier.
     */
    public String getUpdatedByAdminId() {
        return updatedByAdminId;
    }

    /**
     * Returns the edition timestamp.
     *
     * @return timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
