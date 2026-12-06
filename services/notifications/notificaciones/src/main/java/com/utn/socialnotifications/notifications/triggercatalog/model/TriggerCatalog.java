package com.utn.socialnotifications.notifications.triggercatalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * Admin-managed notification trigger catalog entry.
 *
 * <p>Maps to table {@code notification_trigger_catalog} created by migration
 * {@code V6__notification_trigger_catalog.sql}.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "notification_trigger_catalog",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_notification_trigger_catalog_trigger_id",
                columnNames = "trigger_id"))
public class TriggerCatalog {

    /** Catalog entry identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Unique business key following the charset {@code [A-Z0-9_]+}. */
    @Column(name = "trigger_id", nullable = false)
    private String triggerId;

    /** Human-readable trigger name. */
    @Column(name = "trigger_name", nullable = false)
    private String triggerName;

    /** Reference to the notification template used when the trigger fires. */
    @Column(name = "template_id", nullable = false)
    private String templateId;

    /** Operational status of the trigger. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private TriggerStatus status;

    /** Channel the trigger resolves to. */
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false)
    private TriggerChannel channel;

    /** Whether the trigger is mandatory (system-required) and cannot be disabled. */
    @Column(name = "system_required", nullable = false)
    private boolean systemRequired;

    /** Gateway subject id of the admin that last modified the entry. */
    @Column(name = "updated_by_admin_id", nullable = false)
    private String updatedByAdminId;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic-locking version; JPA rejects a save when it no longer matches the stored row. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Required by JPA.
     */
    protected TriggerCatalog() {
        // Required by JPA.
    }

    /**
     * Creates a trigger catalog entry.
     *
     * @param catalogId catalog entry identifier.
     * @param catalogTriggerId unique trigger business key.
     * @param catalogTriggerName human-readable trigger name.
     * @param catalogTemplateId referenced notification template.
     * @param catalogStatus operational status.
     * @param catalogChannel delivery channel.
     * @param catalogAdminId admin subject id.
     * @param createdTimestamp creation timestamp.
     * @param updatedTimestamp last update timestamp.
     */
    public TriggerCatalog(final UUID catalogId,
                          final String catalogTriggerId,
                          final String catalogTriggerName,
                          final String catalogTemplateId,
                          final TriggerStatus catalogStatus,
                          final TriggerChannel catalogChannel,
                          final String catalogAdminId,
                          final Instant createdTimestamp,
                          final Instant updatedTimestamp) {
        this(catalogId, catalogTriggerId, catalogTriggerName, catalogTemplateId, catalogStatus, catalogChannel,
                catalogAdminId, createdTimestamp, updatedTimestamp, false, 0L);
    }

    /**
     * Creates a trigger catalog entry declaring whether it is system-required.
     *
     * @param catalogId catalog entry identifier.
     * @param catalogTriggerId unique trigger business key.
     * @param catalogTriggerName human-readable trigger name.
     * @param catalogTemplateId referenced notification template.
     * @param catalogStatus operational status.
     * @param catalogChannel delivery channel.
     * @param catalogAdminId admin subject id.
     * @param createdTimestamp creation timestamp.
     * @param updatedTimestamp last update timestamp.
     * @param catalogSystemRequired whether the trigger is mandatory.
     */
    public TriggerCatalog(final UUID catalogId,
                          final String catalogTriggerId,
                          final String catalogTriggerName,
                          final String catalogTemplateId,
                          final TriggerStatus catalogStatus,
                          final TriggerChannel catalogChannel,
                          final String catalogAdminId,
                          final Instant createdTimestamp,
                          final Instant updatedTimestamp,
                          final boolean catalogSystemRequired) {
        this(catalogId, catalogTriggerId, catalogTriggerName, catalogTemplateId, catalogStatus, catalogChannel,
                catalogAdminId, createdTimestamp, updatedTimestamp, catalogSystemRequired, 0L);
    }

    /**
     * Reconstructs a catalog entry carrying a known optimistic-locking version.
     *
     * <p>Used when building the updated state from a previously loaded entry, so JPA can
     * detect a concurrent modification against the version actually stored in the database
     * instead of always comparing against the initial value.
     *
     * @param catalogId catalog entry identifier.
     * @param catalogTriggerId unique trigger business key.
     * @param catalogTriggerName human-readable trigger name.
     * @param catalogTemplateId referenced notification template.
     * @param catalogStatus operational status.
     * @param catalogChannel delivery channel.
     * @param catalogAdminId admin subject id.
     * @param createdTimestamp creation timestamp.
     * @param updatedTimestamp last update timestamp.
     * @param catalogVersion optimistic-locking version read from the previous state.
     */
    public TriggerCatalog(final UUID catalogId,
                          final String catalogTriggerId,
                          final String catalogTriggerName,
                          final String catalogTemplateId,
                          final TriggerStatus catalogStatus,
                          final TriggerChannel catalogChannel,
                          final String catalogAdminId,
                          final Instant createdTimestamp,
                          final Instant updatedTimestamp,
                          final long catalogVersion) {
        this(catalogId, catalogTriggerId, catalogTriggerName, catalogTemplateId, catalogStatus, catalogChannel,
                catalogAdminId, createdTimestamp, updatedTimestamp, false, catalogVersion);
    }

    /**
     * Canonical constructor assigning every column including the system-required flag and the
     * optimistic-locking version.
     *
     * @param catalogId catalog entry identifier.
     * @param catalogTriggerId unique trigger business key.
     * @param catalogTriggerName human-readable trigger name.
     * @param catalogTemplateId referenced notification template.
     * @param catalogStatus operational status.
     * @param catalogChannel delivery channel.
     * @param catalogAdminId admin subject id.
     * @param createdTimestamp creation timestamp.
     * @param updatedTimestamp last update timestamp.
     * @param catalogSystemRequired whether the trigger is mandatory.
     * @param catalogVersion optimistic-locking version.
     */
    public TriggerCatalog(final UUID catalogId,
                          final String catalogTriggerId,
                          final String catalogTriggerName,
                          final String catalogTemplateId,
                          final TriggerStatus catalogStatus,
                          final TriggerChannel catalogChannel,
                          final String catalogAdminId,
                          final Instant createdTimestamp,
                          final Instant updatedTimestamp,
                          final boolean catalogSystemRequired,
                          final long catalogVersion) {
        this.id = catalogId;
        this.triggerId = catalogTriggerId;
        this.triggerName = catalogTriggerName;
        this.templateId = catalogTemplateId;
        this.status = catalogStatus;
        this.channel = catalogChannel;
        this.systemRequired = catalogSystemRequired;
        this.updatedByAdminId = catalogAdminId;
        this.createdAt = createdTimestamp;
        this.updatedAt = updatedTimestamp;
        this.version = catalogVersion;
    }

    /**
     * Gets the catalog entry identifier.
     *
     * @return entry identifier.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the unique trigger business key.
     *
     * @return trigger id.
     */
    public String getTriggerId() {
        return triggerId;
    }

    /**
     * Gets the human-readable trigger name.
     *
     * @return trigger name.
     */
    public String getTriggerName() {
        return triggerName;
    }

    /**
     * Gets the referenced notification template.
     *
     * @return template id.
     */
    public String getTemplateId() {
        return templateId;
    }

    /**
     * Gets the operational status.
     *
     * @return trigger status.
     */
    public TriggerStatus getStatus() {
        return status;
    }

    /**
     * Gets the delivery channel.
     *
     * @return trigger channel.
     */
    public TriggerChannel getChannel() {
        return channel;
    }

    /**
     * Gets whether the trigger is mandatory (system-required).
     *
     * @return {@code true} when the trigger cannot be administratively disabled.
     */
    public boolean isSystemRequired() {
        return systemRequired;
    }

    /**
     * Gets the admin subject id of the last modification.
     *
     * @return admin id.
     */
    public String getUpdatedByAdminId() {
        return updatedByAdminId;
    }

    /**
     * Gets the creation timestamp.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets the last update timestamp.
     *
     * @return update timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Gets the optimistic-locking version.
     *
     * @return current version.
     */
    public long getVersion() {
        return version;
    }
}
