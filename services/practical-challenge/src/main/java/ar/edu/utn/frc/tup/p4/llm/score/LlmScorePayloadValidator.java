package ar.edu.utn.frc.tup.p4.llm.score;

import com.fasterxml.jackson.databind.JsonNode;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

import static ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields.requiredText;
import static ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields.requiredUtcInstant;
import static ar.edu.utn.frc.tup.p4.llm.score.LlmEventFields.requiredUuid;

/** Validates evaluator payloads without calculating a grade. */
@SuppressWarnings("PMD.CommentSize")
@Component
@RequiredArgsConstructor
public class LlmScorePayloadValidator {
    // SCORE_* payload fields follow the published llm-service AsyncAPI snake_case schema.
    /** UTC instant after which T07 retries a deferred evaluation. */
    private static final String RETRY_FROM = "retry_from";

    /** Retries performed before the evaluation was given up. */
    private static final String ATTEMPT_COUNT = "attempt_count";

    /** UTC instant at which the retries were exhausted. */
    private static final String OCCURRED_AT = "occurred_at";

    /** Identifier of the rubric version used to grade. */
    private static final String RUBRIC_VERSION_ID = "rubric_version_id";

    /** Kind of rubric used to grade. */
    private static final String RUBRIC_KIND = "rubric_kind";

    /** Allowed kinds of rubrics. */
    private static final Set<String> ALLOWED_RUBRIC_KINDS = Set.of(
            "DEFAULT_INSTITUTIONAL", "MODULAR_CUSTOM");
    /** Dimension keys accepted by the producer's EffectiveRubric. */
    private static final Pattern DIMENSION_KEY = Pattern.compile("[\\p{Ll}\\p{Nd}_]+");
    /** Fixed dimensions of the institutional rubric. */
    private static final Set<String> INSTITUTIONAL_DIMENSIONS = Set.of(
            "autonomy", "clarity", "progression", "compliance", "efficiency");
    /** Highest contractual score. */
    private static final int MAX_SCORE = 100;
    /** Maximum justification length in Unicode code points. */
    private static final int MAX_JUSTIFICATION_LENGTH = 280;
    /** Temporary evaluation failures eligible for T07 retry. */
    private static final Set<String> DEFERRED_REASONS = Set.of(
            "MODEL_UNAVAILABLE", "INVALID_MODEL_RESPONSE", "RUBRIC_UNAVAILABLE");
    /** Terminal reasons for a missing grade. */
    private static final Set<String> NOT_EVALUATED_REASONS = Set.of("NO_CHAT", "NO_USABLE_TUTOR_RESPONSE");

    /**
     * Validates a recognized event payload.
     * @param eventType recognized evaluator event type
     * @param payload external snake_case payload
     * @return original integer score, or null for events without a grade
     */
    public Integer validate(String eventType, JsonNode payload) {
        if (LlmScoreProcessor.SCORE_CALCULATED.equals(eventType)) {
            return calculated(payload);
        }
        rejectGradeFields(payload);
        if (LlmScoreProcessor.SCORE_UNDER_REVIEW.equals(eventType)) {
            underReview(payload);
        } else if (LlmScoreProcessor.SCORE_DEFERRED.equals(eventType)) {
            reason(payload, DEFERRED_REASONS);
            requiredUtcInstant(payload, RETRY_FROM);
        } else {
            if (payload.has(RETRY_FROM)) {
                throw new InvalidLlmEventException("terminal results must not contain retry_from");
            }
            terminal(eventType, payload);
        }
        return null;
    }

    private void underReview(JsonNode payload) {
        if (payload.has(RETRY_FROM)) {
            throw new InvalidLlmEventException("SCORE_UNDER_REVIEW must not contain retry_from");
        }
        requiredUtcInstant(payload, "review_due_at");
        // challenge_id is optional and nullable: an attempt may not belong to a challenge.
        if (payload.hasNonNull("challenge_id")) {
            requiredUuid(payload, "challenge_id");
        }
    }

    private void terminal(String eventType, JsonNode payload) {
        if (LlmScoreProcessor.SCORE_NOT_EVALUATED.equals(eventType)) {
            reason(payload, NOT_EVALUATED_REASONS);
        } else {
            JsonNode count = payload.path(ATTEMPT_COUNT);
            if (!count.isIntegralNumber() || !count.canConvertToInt() || count.asInt() < 1) {
                throw new InvalidLlmEventException("attempt_count must be a positive integer of retries performed");
            }
            requiredUtcInstant(payload, OCCURRED_AT);
        }
    }

    private Integer calculated(JsonNode payload) {
        int score = boundedScore(payload, "score");
        JsonNode dimensions = payload.path("dimensions");
        JsonNode evaluator = payload.path("evaluator");
        if (!dimensions.isObject() || !evaluator.isObject()) {
            throw new InvalidLlmEventException("dimensions and evaluator are required");
        }
        if (dimensions.isEmpty()) {
            throw new InvalidLlmEventException("dimensions must contain at least one dimension");
        }
        dimensions.fieldNames().forEachRemaining(key -> {
            if (!DIMENSION_KEY.matcher(key).matches()) {
                throw new InvalidLlmEventException(
                        "dimension keys must contain only lowercase Unicode letters, decimal digits or underscores");
            }
            boundedScore(dimensions, key);
        });
        requiredText(evaluator, "provider");
        requiredText(evaluator, "model");
        requiredUuid(payload, RUBRIC_VERSION_ID);
        String kind = requiredText(payload, RUBRIC_KIND);
        if (!ALLOWED_RUBRIC_KINDS.contains(kind)) {
            throw new InvalidLlmEventException("rubric_kind must be DEFAULT_INSTITUTIONAL or MODULAR_CUSTOM");
        }
        if ("DEFAULT_INSTITUTIONAL".equals(kind)
                && (dimensions.size() != INSTITUTIONAL_DIMENSIONS.size()
                || !INSTITUTIONAL_DIMENSIONS.stream().allMatch(dimensions::has))) {
            throw new InvalidLlmEventException("DEFAULT_INSTITUTIONAL requires exactly the five institutional dimensions");
        }
        justifications(payload, dimensions);
        return score;
    }

    private void justifications(JsonNode payload, JsonNode dimensions) {
        if (!payload.has("justifications")) {
            return;
        }
        JsonNode values = payload.path("justifications");
        if (!values.isObject()) {
            throw new InvalidLlmEventException("justifications must be an object when present");
        }
        values.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            if (!dimensions.has(entry.getKey()) || !value.isTextual()) {
                throw new InvalidLlmEventException("justifications must map dimension keys to text");
            }
            String content = value.asText();
            int length = content.codePointCount(0, content.length());
            if (length < 1 || length > MAX_JUSTIFICATION_LENGTH) {
                throw new InvalidLlmEventException("justifications must contain 1 to 280 Unicode code points");
            }
        });
    }

    private void rejectGradeFields(JsonNode payload) {
        if (payload.has("score") || payload.has("dimensions") || payload.has("justifications")) {
            throw new InvalidLlmEventException("results without a grade must not contain score, dimensions or justifications");
        }
    }

    private void reason(JsonNode payload, Set<String> allowed) {
        if (!allowed.contains(requiredText(payload, "reason"))) {
            throw new InvalidLlmEventException("reason is not supported");
        }
    }

    private int boundedScore(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt()
                || value.asInt() < 0 || value.asInt() > MAX_SCORE) {
            throw new InvalidLlmEventException(field + " must be an integer from 0 to 100");
        }
        return value.asInt();
    }

}
