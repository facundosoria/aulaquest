package com.utn.socialnotifications.notifications.terms;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.terms.TermsFanOutWriter.TermsNotice;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerGate;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Turns the Terms and Conditions events of tpi-users into one in-app notice per active user (issue #223).
 *
 * <p>The catalog trigger gates each event type. The notice is rendered once from the approved template
 * and written page by page for the ids the {@link ActiveUserDirectory} returns. A cancelled schedule
 * also archives the notices of that scheduled version.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TermsNotificationService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TermsNotificationService.class);

    /** Metric of terms notices skipped because the active user directory is not configured. */
    private static final String SKIPPED_METRIC = "notifications.terms.fanout.skipped";

    /** Profile page, where the user reviews the upcoming or current version. */
    static final String PROFILE_URL = "/profile";

    /** Terms gate, shown once a version is mandatory. */
    static final String ACCEPT_TERMS_URL = "/accept-terms";

    /** Payload field with the version code. */
    private static final String VERSION_CODE = "version_code";

    /** Payload field that tells whether the version must be accepted. */
    private static final String REQUIRES_APPROVAL = "requires_approval";

    /** Payload converted into template variables. */
    private static final TypeReference<Map<String, Object>> PAYLOAD_AS_MAP = new TypeReference<>() { };

    /** Catalog gate of the event type. */
    private final TriggerGate triggerGate;

    /** Renders the approved template. */
    private final NotificationTemplateEngine templateEngine;

    /** Ids of every active user. */
    private final ActiveUserDirectory activeUserDirectory;

    /** Page writer. */
    private final TermsFanOutWriter fanOutWriter;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Metrics. */
    private final MeterRegistry meterRegistry;

    /** Users requested per directory page. */
    private final int pageSize;

    /** Organization-aware fan-out configuration. */
    private final TermsFanOutConfiguration fanOutConfiguration;

    /**
     * Creates the service.
     *
     * @param gate catalog gate.
     * @param engine template engine.
     * @param directory active user directory.
     * @param writer page writer.
     * @param mapper JSON mapper.
     * @param registry metrics.
     * @param organizationAwareConfiguration organization-aware fan-out configuration.
     */
    public TermsNotificationService(final TriggerGate gate,
                                    final NotificationTemplateEngine engine,
                                    final ActiveUserDirectory directory,
                                    final TermsFanOutWriter writer,
                                    final ObjectMapper mapper,
                                    final MeterRegistry registry,
                                    final TermsFanOutConfiguration organizationAwareConfiguration) {
        this.triggerGate = gate;
        this.templateEngine = engine;
        this.activeUserDirectory = directory;
        this.fanOutWriter = writer;
        this.objectMapper = mapper;
        this.meterRegistry = registry;
        this.pageSize = organizationAwareConfiguration.pageSize();
        this.fanOutConfiguration = organizationAwareConfiguration;
    }

    /**
     * Handles one terms event.
     *
     * @param envelope terms event from users.events.
     */
    public void handle(final EventEnvelope<JsonNode> envelope) {
        final UUID organizationId = fanOutConfiguration.resolveOrganization(envelope.organizationId());
        final String eventType = envelope.eventType();
        final JsonNode payload = envelope.payload();
        final String versionCode = payload == null ? null : payload.path(VERSION_CODE).asText(null);
        if (versionCode == null || versionCode.isBlank()) {
            LOGGER.warn("Skipping {} eventId={}: version_code is missing", eventType, envelope.eventId());
            return;
        }
        if (triggerGate.route(envelope).isEmpty()) {
            return;
        }
        if (TermsEventTypes.SCHEDULE_CANCELLED.equals(eventType)) {
            int archived = fanOutWriter.archive(TermsEventTypes.SCHEDULED, versionCode, organizationId);
            LOGGER.info("Archived {} scheduled terms notices for version {}", archived, versionCode);
        }
        final String templateKey = templateKey(eventType, payload);
        final RenderedNotification rendered = templateEngine.render(templateKey, variables(payload));
        if (!rendered.templateFound()) {
            LOGGER.warn("Skipping {} eventId={}: no approved template for {}",
                    eventType, envelope.eventId(), templateKey);
            return;
        }
        fanOut(new TermsNotice(envelope.eventId(), eventType, versionCode, rendered.title(), rendered.body(),
                targetUrl(eventType)), envelope, organizationId);
    }

    private void fanOut(final TermsNotice notice, final EventEnvelope<JsonNode> envelope, final UUID organizationId) {
        if (!activeUserDirectory.isConfigured()) {
            LOGGER.warn("Skipping fan-out of {} eventId={} version={}: active user directory not configured",
                    notice.notificationType(), envelope.eventId(), notice.versionCode());
            Counter.builder(SKIPPED_METRIC).tag("event_type", notice.notificationType())
                    .register(meterRegistry).increment();
            return;
        }
        int page = 0;
        int written = 0;
        ActiveUserDirectory.ActiveUserPage users;
        List<UUID> ids;
        do {
            users = activeUserDirectory.fetch(page, pageSize, organizationId);
            ids = users.userIds() == null ? List.of() : users.userIds();
            List<UUID> organizationUsers = fanOutConfiguration.usersInOrganization(ids, organizationId);
            written += fanOutWriter.writePage(organizationUsers, organizationId, notice);
            page++;
        } while (!users.last() && !ids.isEmpty());
        LOGGER.info("Fanned out {} version={}: rows={}, pages={}",
                notice.notificationType(), notice.versionCode(), written, page);
    }

    /**
     * Picks the template of an event. A published version that must be accepted uses its own template,
     * because templates have no conditionals.
     *
     * @param eventType event type.
     * @param payload event payload.
     * @return template key.
     */
    static String templateKey(final String eventType, final JsonNode payload) {
        if (TermsEventTypes.PUBLISHED.equals(eventType) && payload.path(REQUIRES_APPROVAL).asBoolean(false)) {
            return TermsEventTypes.PUBLISHED_REQUIRES_APPROVAL;
        }
        return eventType;
    }

    /**
     * Deep link of an event. Once a version is mandatory the user goes straight to the terms gate.
     *
     * @param eventType event type.
     * @return relative URL.
     */
    static String targetUrl(final String eventType) {
        return TermsEventTypes.ENFORCEMENT_REACHED.equals(eventType) ? ACCEPT_TERMS_URL : PROFILE_URL;
    }

    private Map<String, Object> variables(final JsonNode payload) {
        Map<String, Object> raw = objectMapper.convertValue(payload, PAYLOAD_AS_MAP);
        return raw == null ? Map.of() : raw;
    }
}
