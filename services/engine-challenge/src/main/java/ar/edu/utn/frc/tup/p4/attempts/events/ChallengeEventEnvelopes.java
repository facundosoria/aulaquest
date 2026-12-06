package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads the envelopes of the shared challenge event topic: parses the JSON and tells which content
 * owner, if any, the {@code producer} belongs to. The accepted names come from configuration so a
 * producer rename only needs a property change (#295). It also checks the event belongs to the
 * organization of the row it names.
 */
@SuppressWarnings("PMD.CommentSize")
public class ChallengeEventEnvelopes {
    /** Envelope parsing logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeEventEnvelopes.class);
    /** Tema 05 producers while it moves to the platform naming: current and new name. */
    public static final String DEFAULT_PRACTICAL = "practical-challenge-service,tema-05-practical-challenge-service";
    /** Tema 04 producers while it moves to the platform naming: current and new name. */
    public static final String DEFAULT_THEORETICAL =
            "theoretical-challenge-service,tema-04-theoretical-challenge-service";
    /** First practical content notification. */
    private static final String PRACTICAL_CONTENT_PERSISTED = "PRACTICAL_CONTENT_PERSISTED";
    /** First theoretical content notification. */
    private static final String THEORETICAL_CONTENT_PERSISTED = "THEORETICAL_CONTENT_PERSISTED";
    /** Jackson 3 event envelope parser; it reads decimals exactly instead of as doubles. */
    private final ObjectMapper objectMapper;
    /** Accepted Tema 04 and Tema 05 producers. */
    private final ChallengeEventProducers producers;
    /** Organization check against the row each event names. */
    private final EventOrganizationGuard organizations;

    /**
     * @param mapper Boot-configured event parser
     * @param practicalProducers accepted Tema 05 producer names
     * @param theoreticalProducers accepted Tema 04 producer names
     * @param organizationGuard organization check against the row each event names
     */
    @Autowired
    public ChallengeEventEnvelopes(ObjectMapper mapper,
            @Value("${app.kafka.practical-producers:" + DEFAULT_PRACTICAL + "}") List<String> practicalProducers,
            @Value("${app.kafka.theoretical-producers:" + DEFAULT_THEORETICAL + "}") List<String> theoreticalProducers,
            EventOrganizationGuard organizationGuard) {
        this(mapper, ChallengeEventProducers.of(practicalProducers, theoreticalProducers), organizationGuard);
    }

    /**
     * @param mapper event parser
     * @param acceptedProducers accepted producers by content owner
     * @param organizationGuard organization check against the row each event names
     */
    public ChallengeEventEnvelopes(ObjectMapper mapper, ChallengeEventProducers acceptedProducers,
            EventOrganizationGuard organizationGuard) {
        // A reported weight or score must keep its precision: the default tree parses decimals
        // as doubles and would round every reported value before the engine can use it.
        objectMapper = mapper.rebuild()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .build();
        producers = acceptedProducers;
        organizations = organizationGuard;
    }

    /** Rejects a content event about a challenge of another organization.
     * @param event parsed envelope
     * @param challengeId challenge the event names
     */
    public void requireChallengeOrganization(JsonNode event, UUID challengeId) {
        organizations.requireChallenge(event, challengeId);
    }

    /** Rejects an attempt event about an attempt of another organization.
     * @param event parsed envelope
     * @param attemptId attempt the event names
     */
    public void requireAttemptOrganization(JsonNode event, UUID attemptId) {
        organizations.requireAttempt(event, attemptId);
    }

    /**
     * Parses one raw envelope.
     *
     * @param message UTF-8 JSON message
     * @return the parsed envelope
     * @throws tools.jackson.core.JacksonException when the message is not valid JSON
     */
    public JsonNode parse(String message) {
        return objectMapper.readTree(message);
    }

    /**
     * Reads a top-level envelope field, empty when it is absent or null. Jackson 3 refuses to read
     * a missing node as text, and a foreign event may omit any field.
     *
     * @param event parsed envelope
     * @param name envelope field name
     * @return the field text, or empty
     */
    public String field(JsonNode event, String name) {
        JsonNode value = event.path(name);
        return value.isMissingNode() || value.isNull() ? "" : value.asText();
    }

    /** Checks whether an event type is a content registration fact of its producer's owner.
     * @param owner content owner of the producer
     * @param type event type
     * @return true if content persisted event
     */
    public boolean isContentEvent(ChallengeType owner, String type) {
        return owner == ChallengeType.PRACTICAL && PRACTICAL_CONTENT_PERSISTED.equals(type)
                || owner == ChallengeType.THEORETICAL && THEORETICAL_CONTENT_PERSISTED.equals(type);
    }

    /** Checks whether an event type is an attempt transition fact.
     * @param type event type
     * @return true if finalized or corrected event
     */
    public boolean isAttemptEvent(String type) {
        return AttemptFactTransitions.FINALIZED.equals(type)
                || AttemptFactTransitions.CORRECTED.equals(type)
                || AttemptGradeRectification.RECTIFIED.equals(type);
    }

    /**
     * Content owner of a producer.
     *
     * @param producer {@code producer} of the envelope
     * @return challenge type the producer owns, or empty when it is not accepted
     */
    public Optional<ChallengeType> ownerOf(String producer) {
        return producers.typeOf(producer);
    }

    /**
     * Whether a producer looks like a Tema 04 or Tema 05 service the engine does not accept.
     *
     * @param producer {@code producer} of the envelope
     * @return true when the name follows the content team convention but is not listed
     */
    public boolean isUnlistedContentProducer(String producer) {
        return producers.isUnlistedContentProducer(producer);
    }

    /**
     * Accepted Tema 05 producers.
     *
     * @return unmodifiable names, in configuration order
     */
    public Set<String> practicalProducers() {
        return producers.practical();
    }

    /**
     * Accepted Tema 04 producers.
     *
     * @return unmodifiable names, in configuration order
     */
    public Set<String> theoreticalProducers() {
        return producers.theoretical();
    }

    /**
     * Reads a grade rectification payload assuming practical origin for optional criterion breakdown fields.
     *
     * @param attemptId attempt identity already read from the payload
     * @param payload event payload node
     * @return rectification fact; values are validated by the use case
     * @throws IllegalArgumentException when a base field has the wrong JSON type or date format
     */
    public GradeRectificationFact rectification(UUID attemptId, JsonNode payload) {
        return rectification(attemptId, payload, ChallengeType.PRACTICAL);
    }

    /**
     * Reads a grade rectification payload (contracts G04-Motor v0.5 and G05-Motor v0.3).
     * Practical revisions may carry {@code criteria} and {@code required_minimums_met}; shape errors
     * in those new fields are carried in {@link GradeRectificationFact#criteriaValidationError()} so
     * the use case can record a durable {@code CONFLICT} instead of rejecting the message to DLT.
     * For non-practical origins, new fields are ignored with a warning even if malformed.
     *
     * @param attemptId attempt identity already read from the payload
     * @param payload event payload node
     * @param owner content owner of the producer
     * @return rectification fact; values are validated by the use case
     * @throws IllegalArgumentException when a base field has the wrong JSON type or date format
     */
    public GradeRectificationFact rectification(UUID attemptId, JsonNode payload, ChallengeType owner) {
        JsonNode revision = payload.path("grade_revision");
        if (!revision.isIntegralNumber()) {
            throw new IllegalArgumentException("Grade rectification revision must be an integer");
        }
        Instant rectifiedAt;
        try {
            rectifiedAt = Instant.parse(field(payload, "rectified_at"));
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException("Grade rectification date must be ISO-8601 UTC", invalid);
        }
        JsonNode waived = payload.get("minimums_waived");
        if (waived != null && !waived.isBoolean()) {
            throw new IllegalArgumentException("Grade rectification minimums_waived must be a boolean");
        }
        BigDecimal previousQuality = decimal(payload, "previous_quality");
        BigDecimal quality = decimal(payload, "quality");
        String auditId = field(payload, "audit_id");
        String reason = field(payload, "reason");
        String performedByUserId = field(payload, "performed_by_user_id");
        boolean minimumsWaived = waived != null && waived.booleanValue();

        if (owner != ChallengeType.PRACTICAL) {
            if (payload.has(RectifiedCriteriaParser.CRITERIA_FIELD)
                    || payload.has(RectifiedCriteriaParser.REQUIRED_MINIMUMS_MET_FIELD)) {
                LOGGER.warn("GRADE_RECTIFICATION_NEW_FIELDS_IGNORED attemptId={} owner={} revision={}",
                        attemptId, owner, revision.intValue());
            }
            return new GradeRectificationFact(attemptId, revision.intValue(), previousQuality, quality,
                    auditId, reason, performedByUserId, rectifiedAt, minimumsWaived, null, null, null);
        }

        RectifiedCriteriaParser.Result parsed = RectifiedCriteriaParser.parse(payload);
        return new GradeRectificationFact(attemptId, revision.intValue(), previousQuality, quality,
                auditId, reason, performedByUserId, rectifiedAt, minimumsWaived,
                parsed.criteria(), parsed.requiredMinimumsMet(), parsed.validationError());
    }

    /** Reads a correction without coercing its score or optional minimum constraint.
     * @param payload correction payload
     * @param owner accepted content owner
     * @return original correction fact
     */
    public CorrectionFact correction(JsonNode payload, ChallengeType owner) {
        JsonNode score = payload.path("quality");
        if (!score.isNull() && !score.isMissingNode() && !score.isNumber()) {
            throw new IllegalArgumentException("Correction quality must be a number");
        }
        BigDecimal quality = score.isNull() || score.isMissingNode() ? null : score.decimalValue();
        JsonNode minimums = payload.get("required_minimums_met");
        if (minimums != null && (owner != ChallengeType.PRACTICAL || !minimums.isBoolean())) {
            throw new IllegalArgumentException("Required minimums must be a practical boolean constraint");
        }
        return new CorrectionFact(payload.path("status").asText(), quality, field(payload, "correction_id"), 1,
                minimums == null ? null : minimums.booleanValue());
    }

    private static BigDecimal decimal(JsonNode payload, String name) {
        JsonNode value = payload.path(name);
        if (!value.isNumber()) {
            throw new IllegalArgumentException("Grade rectification " + name + " must be a number");
        }
        return value.decimalValue();
    }

}
