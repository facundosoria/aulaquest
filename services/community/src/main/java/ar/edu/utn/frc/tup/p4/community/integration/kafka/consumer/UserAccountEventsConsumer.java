package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.users.services.AccountDeactivationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.function.Function;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code users.events} and reflects account deactivations.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class UserAccountEventsConsumer extends AbstractConsumer {

    /** Event type that deactivates an account. */
    private static final String ACCOUNT_DEACTIVATED = "ACCOUNT_DEACTIVATED";

    /** Contract version consumed from {@code users.events}. */
    private static final int EXPECTED_VERSION = 1;

    /** Logger of the users consumer. */
    private static final Logger LOG = LoggerFactory.getLogger(UserAccountEventsConsumer.class);

    /** Account deactivation use case. */
    private final AccountDeactivationService accountDeactivationService;

    /**
     * Constructor with dependency injection.
     *
     * @param pObjectMapper Jackson mapper used to read the envelope
     * @param pProcessedEventRepository deduplication store of processed events
     * @param pAccountDeactivationService account deactivation use case
     * @param usersProducer expected producer of {@code users.events}
     */
    @Autowired
    public UserAccountEventsConsumer(final ObjectMapper pObjectMapper,
                                     final ProcessedEventRepository pProcessedEventRepository,
                                     final AccountDeactivationService pAccountDeactivationService,
                                     @Value("${app.events.users.producer:tema-01-users-service}")
                                     final String usersProducer) {
        super(pObjectMapper, pProcessedEventRepository, usersProducer, EXPECTED_VERSION);
        this.accountDeactivationService = pAccountDeactivationService;
    }

    /**
     * Adapts a {@code users.events} record and delegates validation,
     * deduplication and dispatch to {@link #handle}.
     *
     * @param record raw envelope record
     * @param acknowledgment offset acknowledgment
     */
    @KafkaListener(
            topics = "${app.events.users.topic:users.events}",
            groupId = "${app.events.users.group-id:community-service-users}")
    public void listen(final ConsumerRecord<String, String> record, final Acknowledgment acknowledgment) {
        handle(record.value(), record.topic(), acknowledgment, organizationHeader(record));
    }

    /**
     * Platform accounts have no organization, so no event of this topic requires one.
     *
     * @param eventType event type of the envelope
     * @return always false
     */
    @Override
    protected boolean requiresOrganization(final String eventType) {
        return false;
    }

    /**
     * Applies an account deactivation once per event,
     * ignoring the other event types of {@code users.events}.
     *
     * @param envelope validated envelope
     * @param payload event payload
     * @param topic event topic
     */
    @Override
    protected void processEvent(final Envelope envelope, final JsonNode payload, final String topic) {
        if (!ACCOUNT_DEACTIVATED.equals(envelope.eventType())) {
            LOG.debug("Ignoring event_type={} on users.events", envelope.eventType());
            return;
        }

        final UUID eventId = UUID.fromString(envelope.eventId());
        // Platform accounts carry no organization: deactivation is idempotent and the dedup store needs one.
        final UUID organizationId = envelope.organizationId();
        if (organizationId != null && isAlreadyProcessed(eventId, topic, organizationId)) {
            LOG.info("Ignoring duplicate event_id={} on {}", eventId, topic);
            return;
        }

        // Read every field before touching anything: a bad event goes to the DLT whole.
        final UUID userId = field(payload, "user_id", UUID::fromString);
        final UUID deactivatedBy = field(payload, "deactivated_by", UUID::fromString);
        final Instant deactivatedAt = field(payload, "deactivated_at", Instant::parse);

        // Users deactivates the whole account, so its assignments go in every organization.
        final int revoked = accountDeactivationService.deactivate(userId, deactivatedBy, deactivatedAt);
        LOG.info("Account {} deactivated: {} moderator assignment(s) revoked", userId, revoked);
        if (organizationId != null) {
            markProcessed(eventId, topic, organizationId);
        }
    }

    private static <T> T field(final JsonNode payload, final String name, final Function<String, T> parser) {
        final JsonNode value = payload == null ? null : payload.get(name);
        if (value == null || value.isNull() || value.asText().isBlank()) {
            throw new IllegalArgumentException(ACCOUNT_DEACTIVATED + " without a usable " + name);
        }
        try {
            return parser.apply(value.asText());
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new IllegalArgumentException(ACCOUNT_DEACTIVATED + " with a malformed " + name, e);
        }
    }
}
