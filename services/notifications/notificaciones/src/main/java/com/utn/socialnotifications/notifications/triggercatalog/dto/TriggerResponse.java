package com.utn.socialnotifications.notifications.triggercatalog.dto;

import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerCatalog;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import java.time.Instant;

/**
 * API response for a notification trigger catalog entry.
 *
 * @param triggerId trigger business key.
 * @param triggerName human-readable trigger name.
 * @param templateId referenced notification template.
 * @param status operational status.
 * @param channel delivery channel.
 * @param systemRequired whether the trigger is mandatory and protected from deactivation.
 * @param updatedByAdminId admin subject id of the last modification.
 * @param updatedAt last update timestamp.
 */
@SuppressWarnings("PMD.CommentSize")
public record TriggerResponse(String triggerId,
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
     * @param responseTriggerId trigger business key.
     * @param responseTriggerName human-readable trigger name.
     * @param responseTemplateId referenced notification template.
     * @param responseStatus operational status.
     * @param responseChannel delivery channel.
     * @param responseAdminId admin subject id of the last modification.
     * @param responseUpdatedAt last update timestamp.
     */
    public TriggerResponse(final String responseTriggerId,
                           final String responseTriggerName,
                           final String responseTemplateId,
                           final TriggerStatus responseStatus,
                           final TriggerChannel responseChannel,
                           final String responseAdminId,
                           final Instant responseUpdatedAt) {
        this(responseTriggerId, responseTriggerName, responseTemplateId, responseStatus, responseChannel,
                false, responseAdminId, responseUpdatedAt);
    }

    /**
     * Maps a cache entry to its API representation.
     *
     * @param entry cache entry to map.
     * @return API response mirroring the entry.
     */
    public static TriggerResponse from(final TriggerCatalogCacheEntry entry) {
        return new TriggerResponse(entry.triggerId(), entry.triggerName(), entry.templateId(),
                entry.status(), entry.channel(), entry.systemRequired(), entry.updatedByAdminId(),
                entry.updatedAt());
    }

    /**
     * Maps a database entity to its API representation.
     *
     * @param entry database entity to map.
     * @return API response mirroring the entity.
     */
    public static TriggerResponse from(final TriggerCatalog entry) {
        return new TriggerResponse(entry.getTriggerId(), entry.getTriggerName(), entry.getTemplateId(),
                entry.getStatus(), entry.getChannel(), entry.isSystemRequired(), entry.getUpdatedByAdminId(),
                entry.getUpdatedAt());
    }
}
