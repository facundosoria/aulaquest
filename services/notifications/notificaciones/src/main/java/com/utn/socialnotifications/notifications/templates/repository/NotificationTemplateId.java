package com.utn.socialnotifications.notifications.templates.repository;

import java.io.Serializable;
import java.util.Objects;

/**
 * Composite primary key of notification_templates: (template_id, version).
 * Required by JPA as an {@code @IdClass}; hence the no-arg constructor.
 */
public class NotificationTemplateId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Template identifier. */
    private String templateId;

    /** Version number. */
    private Integer version;

    /** Required by JPA. */
    protected NotificationTemplateId() {
        // Required by JPA.
    }

    /**
     * Creates a key.
     *
     * @param templateIdValue template identifier.
     * @param versionValue version number.
     */
    public NotificationTemplateId(final String templateIdValue, final Integer versionValue) {
        this.templateId = templateIdValue;
        this.version = versionValue;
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
     * Compares keys by both components.
     *
     * @param other object to compare with.
     * @return true when both components are equal.
     */
    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof NotificationTemplateId that)) {
            return false;
        }
        return Objects.equals(templateId, that.templateId) && Objects.equals(version, that.version);
    }

    /**
     * Hash of both components.
     *
     * @return hash code.
     */
    @Override
    public int hashCode() {
        return Objects.hash(templateId, version);
    }
}
