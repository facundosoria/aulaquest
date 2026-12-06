package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeClosureService;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeClosureCommand;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.Locale;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code challenges.events} and records challenge closures.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChallengeEventsConsumer extends AbstractConsumer {

    /** Event type for a successfully completed challenge attempt. */
    private static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** Event type for an attempt that expired without a timely delivery. */
    private static final String ATTEMPT_EXPIRED = "ATTEMPT_EXPIRED";

    /** Event type for an attempt that was aborted, including a late delivery rejected on arrival. */
    private static final String CHALLENGE_ABORTED = "CHALLENGE_ABORTED";

    /** Payload field carrying the user identifier. */
    private static final String ID_USER = "id_user";

    /** Payload field carrying the challenge identifier. */
    private static final String CHALLENGE_ID = "challenge_id";

    /** Payload field carrying the cohort identifier (course_cohort_id). */
    private static final String ID_COURSE = "id_course";

    /** Maximum fraction digits for nanoseconds in timestamps. */
    private static final int MAX_FRACTION_DIGITS = 9;

    /** Contract version consumed from {@code challenges.events}. */
    private static final int EXPECTED_VERSION = 1;

    /** Formatter that supports full ISO-8601 timestamps with optional seconds, nanos and offsets (defaults to UTC). */
    private static final DateTimeFormatter TIMESTAMP_PARSER = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .append(DateTimeFormatter.ISO_LOCAL_DATE)
            .appendLiteral('T')
            .appendValue(ChronoField.HOUR_OF_DAY, 2)
            .appendLiteral(':')
            .appendValue(ChronoField.MINUTE_OF_HOUR, 2)
            .optionalStart()
            .appendLiteral(':')
            .appendValue(ChronoField.SECOND_OF_MINUTE, 2)
            .optionalStart()
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, MAX_FRACTION_DIGITS, true)
            .optionalEnd()
            .optionalEnd()
            .optionalStart()
            .appendOffset("+HH:MM", "Z")
            .optionalEnd()
            .optionalStart()
            .appendOffset("+HHMM", "+0000")
            .optionalEnd()
            .optionalStart()
            .appendOffset("+HH", "+00")
            .optionalEnd()
            .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
            .parseDefaulting(ChronoField.NANO_OF_SECOND, 0)
            .parseDefaulting(ChronoField.OFFSET_SECONDS, 0)
            .toFormatter(Locale.ROOT)
            .withZone(ZoneOffset.UTC);

    /** Logger of the challenges consumer. */
    private static final Logger LOG = LoggerFactory.getLogger(ChallengeEventsConsumer.class);

    /** Challenge closure service. */
    private final ChallengeClosureService challengeClosureService;

    /** Cohort ownership validator for challenge events. */
    private final CohortCommunityService cohortCommunityService;

    /**
     * Constructor with dependency injection.
     *
     * @param pObjectMapper Jackson mapper used to read the envelope
     * @param pProcessedEventRepository deduplication store of processed events
     * @param pChallengeClosureService challenge closure service
     * @param pCohortCommunityService validates cohort ownership
     * @param challengesProducer expected producer of {@code challenges.events}
     */
    public ChallengeEventsConsumer(
            final ObjectMapper pObjectMapper,
            final ProcessedEventRepository pProcessedEventRepository,
            final ChallengeClosureService pChallengeClosureService,
            final CohortCommunityService pCohortCommunityService,
            @Value("${app.events.challenges.producer:tema-03-challenges-service}")
            final String challengesProducer) {
        super(pObjectMapper, pProcessedEventRepository, challengesProducer, EXPECTED_VERSION);
        this.challengeClosureService = pChallengeClosureService;
        this.cohortCommunityService = pCohortCommunityService;
    }

    /**
     * Adapts a {@code challenges.events} record and delegates validation,
     * deduplication and dispatch to {@link #handle}.
     *
     * @param record raw envelope record
     * @param acknowledgment offset acknowledgment
     */
    @KafkaListener(
            topics = "${app.events.challenges.topic:challenges.events}",
            groupId = "${app.events.challenges.group-id:community-service-challenges}")
    public void listen(final ConsumerRecord<String, String> record, final Acknowledgment acknowledgment) {
        handle(record.value(), record.topic(), acknowledgment, organizationHeader(record));
    }

    /**
     * Only the handled types need an organization; global events such as
     * {@code PARAMETER_CATALOG_DECLARED} carry none and are skipped.
     *
     * @param eventType event type of the envelope
     * @return true for the types this consumer processes
     */
    @Override
    protected boolean requiresOrganization(final String eventType) {
        return CHALLENGE_COMPLETED.equals(eventType) || ATTEMPT_EXPIRED.equals(eventType)
                || CHALLENGE_ABORTED.equals(eventType);
    }

    /**
     * Handles challenge events. {@code CHALLENGE_COMPLETED} (D18) records the closure and
     * invalidates the release evaluation cache; {@code ATTEMPT_EXPIRED} and {@code CHALLENGE_ABORTED}
     * also change a challenge's open attempts in the Engine, so they invalidate the same cache without
     * recording a closure (D9, D18). Any other event type is ignored.
     *
     * @param envelope validated envelope
     * @param payload event payload
     * @param topic event topic
     */
    @Override
    protected void processEvent(final Envelope envelope, final JsonNode payload, final String topic) {
        final String eventType = envelope.eventType();
        if (ATTEMPT_EXPIRED.equals(eventType) || CHALLENGE_ABORTED.equals(eventType)) {
            handleAttemptChange(envelope, payload, topic, eventType);
            return;
        }
        if (!CHALLENGE_COMPLETED.equals(eventType)) {
            LOG.info("Ignoring event_type={} on challenges.events", eventType);
            return;
        }

        final UUID eventId = UUID.fromString(envelope.eventId());
        final UUID organizationId = resolveOrganization(envelope);
        if (isAlreadyProcessed(eventId, topic, organizationId)) {
            LOG.info("Ignoring duplicate event event_id={} on topic={}", eventId, topic);
            return;
        }

        final UUID userId = requiredUuid(payload, ID_USER, eventType);
        final UUID challengeId = requiredUuid(payload, CHALLENGE_ID, eventType);
        final UUID cohortId = requiredUuid(payload, ID_COURSE, eventType);
        cohortCommunityService.validateEventOrganization(cohortId, organizationId);
        final Instant closedAt = parseTimestamp(envelope.timestamp(), eventType);

        challengeClosureService.processClosure(
                eventId, topic, new ChallengeClosureCommand(
                        userId, challengeId, cohortId, organizationId, closedAt, eventType));
    }

    /**
     * Invalidates the release evaluation cache of {@code (id_course, challenge_id)} for an attempt
     * that expired or was aborted, without recording a closure in {@code challenge_closures}.
     *
     * @param envelope validated envelope
     * @param payload event payload
     * @param topic event topic
     * @param eventType the concrete event type ({@code ATTEMPT_EXPIRED} or {@code CHALLENGE_ABORTED})
     */
    private void handleAttemptChange(
            final Envelope envelope, final JsonNode payload, final String topic, final String eventType) {
        final UUID eventId = UUID.fromString(envelope.eventId());
        final UUID organizationId = resolveOrganization(envelope);
        if (isAlreadyProcessed(eventId, topic, organizationId)) {
            LOG.info("Ignoring duplicate event event_id={} on topic={}", eventId, topic);
            return;
        }

        final UUID challengeId = requiredUuid(payload, CHALLENGE_ID, eventType);
        final UUID cohortId = requiredUuid(payload, ID_COURSE, eventType);
        cohortCommunityService.validateEventOrganization(cohortId, organizationId);

        challengeClosureService.invalidateEvaluation(cohortId, challengeId);
        LOG.info("Invalidated release evaluation after event_type={}: cohort={}, challenge={}",
                eventType, cohortId, challengeId);
    }

    private static UUID requiredUuid(final JsonNode payload, final String fieldName, final String eventType) {
        final JsonNode node = payload == null ? null : payload.get(fieldName);
        if (node == null || node.isNull()) {
            throw new IllegalArgumentException(eventType + " without " + fieldName);
        }
        if (!node.isTextual()) {
            throw new IllegalArgumentException(eventType + " with non-textual " + fieldName);
        }
        if (node.asText().isBlank()) {
            throw new IllegalArgumentException(eventType + " without a usable " + fieldName);
        }
        try {
            return UUID.fromString(node.asText());
        } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException(eventType + " with a malformed " + fieldName, e);
        }
    }

    private static Instant parseTimestamp(final String timestamp, final String eventType) {
        if (timestamp == null || timestamp.isBlank()) {
            throw new IllegalArgumentException(eventType + " without a usable timestamp");
        }
        try {
            return Instant.from(TIMESTAMP_PARSER.parse(timestamp));
        } catch (final DateTimeParseException e) {
            throw new IllegalArgumentException(eventType + " with a malformed timestamp", e);
        }
    }
}
