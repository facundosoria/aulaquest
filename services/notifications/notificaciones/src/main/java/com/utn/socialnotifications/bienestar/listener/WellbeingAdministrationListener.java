package com.utn.socialnotifications.bienestar.listener;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.service.WellbeingLivesLimitService;
import com.utn.socialnotifications.common.event.ConfigurationEventOrganization;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Invalidates the cached lives ceilings when Backoffice changes PAR-12.
 *
 * <p>An envelope with {@code organization_id} drops the ceilings of that organization only; an envelope
 * without it changed the platform default and drops them all. An event for organization A never
 * touches the ceilings of organization B.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingAdministrationListener {

    /** Event type emitted by Backoffice for a global parameter change. */
    private static final String GLOBAL_CONFIGURATION_CHANGED = "GLOBAL_CONFIGURATION_CHANGED";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingAdministrationListener.class);

    /** Lives ceiling cache. */
    private final WellbeingLivesLimitService livesLimitService;

    /** JSON parser. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the listener.
     *
     * @param service lives ceiling cache.
     * @param mapper JSON parser.
     */
    public WellbeingAdministrationListener(final WellbeingLivesLimitService service,
                                           final ObjectMapper mapper) {
        this.livesLimitService = Objects.requireNonNull(service, "service must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    private void invalidate(final JsonNode root) {
        final Optional<UUID> organization = ConfigurationEventOrganization.of(root);
        if (organization.isPresent()) {
            LOGGER.info("Invalidating the wellbeing lives ceilings of organization {} because PAR-12 changed",
                    organization.get());
            livesLimitService.invalidateOrganization(organization.get());
        } else {
            LOGGER.info("Invalidating the wellbeing lives ceilings of every organization because the platform "
                    + "PAR-12 changed");
            livesLimitService.invalidateAll();
        }
    }

    /**
     * Consumes one administration event.
     *
     * @param message raw JSON envelope.
     * @param acknowledgment manual acknowledgment.
     */
    @KafkaListener(topics = "${app.kafka.topics.administration-events:administration.events}",
            groupId = "tema-11-bienestar-lives-${HOSTNAME:local}")
    public void onAdministrationEvent(final String message, final Acknowledgment acknowledgment) {
        try {
            final JsonNode root = objectMapper.readTree(message);
            final String eventType = root.path("event_type").asText(root.path("eventType").asText(""));
            if (!GLOBAL_CONFIGURATION_CHANGED.equals(eventType)) {
                return;
            }
            final JsonNode payload = root.path("payload");
            final String parameterKey = payload.path("param_key")
                    .asText(payload.path("parameter_key").asText(payload.path("key").asText(null)));
            if (WellbeingLivesLimitService.PARAM_MAX_LIVES.equalsIgnoreCase(parameterKey)) {
                invalidate(root);
            }
        } catch (JacksonException | IllegalArgumentException malformed) {
            LOGGER.error("Malformed administration event; skipping it", malformed);
        } finally {
            if (acknowledgment != null) {
                acknowledgment.acknowledge();
            }
        }
    }
}
