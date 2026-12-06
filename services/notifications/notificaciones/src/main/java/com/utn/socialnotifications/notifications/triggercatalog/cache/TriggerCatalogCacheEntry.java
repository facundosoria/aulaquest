package com.utn.socialnotifications.notifications.triggercatalog.cache;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import java.time.Instant;

/**
 * Immutable cache representation of a catalog entry.
 *
 * @param triggerId trigger business key.
 * @param triggerName human-readable trigger name.
 * @param templateId referenced notification template.
 * @param status operational status.
 * @param channel delivery channel.
 * @param systemRequired whether the trigger is mandatory and protected from deactivation.
 * @param updatedByAdminId admin subject id of the last modification.
 * @param updatedAt last update timestamp, used as the cache data-freshness watermark.
 */
@SuppressWarnings("PMD.CommentSize")
public record TriggerCatalogCacheEntry(String triggerId,
                                       String triggerName,
                                       String templateId,
                                       TriggerStatus status,
                                       TriggerChannel channel,
                                       boolean systemRequired,
                                       String updatedByAdminId,
                                       Instant updatedAt) {

    /**
     * Backward-compatible constructor defaulting systemRequired to false.
     *
     * @param entryTriggerId trigger business key.
     * @param entryTriggerName human-readable trigger name.
     * @param entryTemplateId referenced notification template.
     * @param entryStatus operational status.
     * @param entryChannel delivery channel.
     * @param entryAdminId admin subject id.
     * @param entryUpdatedAt last update timestamp.
     */
    public TriggerCatalogCacheEntry(final String entryTriggerId,
                                   final String entryTriggerName,
                                   final String entryTemplateId,
                                   final TriggerStatus entryStatus,
                                   final TriggerChannel entryChannel,
                                   final String entryAdminId,
                                   final Instant entryUpdatedAt) {
        this(entryTriggerId, entryTriggerName, entryTemplateId, entryStatus, entryChannel, false,
                entryAdminId, entryUpdatedAt);
    }
}
