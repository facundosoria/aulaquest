package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Parses and shape-validates practical {@code criteria} and {@code required_minimums_met} fields
 * on {@code CHALLENGE_GRADE_RECTIFIED} payloads without silent type coercions.
 */
@SuppressWarnings("PMD.CommentSize")
final class RectifiedCriteriaParser {

    /** Field carrying the practical revision breakdown. */
    static final String CRITERIA_FIELD = "criteria";
    /** Field carrying whether required minimums are met in the revision. */
    static final String REQUIRED_MINIMUMS_MET_FIELD = "required_minimums_met";

    private RectifiedCriteriaParser() {
        // Package-local parser helper only.
    }

    /**
     * Parses optional practical breakdown fields from a rectification payload.
     * Shape or range errors are returned in {@link Result#validationError()} instead of throwing.
     *
     * @param payload event payload node
     * @return parsed criteria, minimum constraint, and any validation error
     */
    static Result parse(JsonNode payload) {
        Boolean requiredMinimumsMet = null;
        JsonNode minimumsNode = payload.get(REQUIRED_MINIMUMS_MET_FIELD);
        if (minimumsNode != null && !minimumsNode.isNull()) {
            if (!minimumsNode.isBoolean()) {
                return new Result(null, null, "required_minimums_met must be a boolean");
            }
            requiredMinimumsMet = minimumsNode.booleanValue();
        }
        JsonNode criteriaNode = payload.get(CRITERIA_FIELD);
        if (criteriaNode == null || criteriaNode.isNull()) {
            return new Result(null, requiredMinimumsMet, null);
        }
        if (!criteriaNode.isArray()) {
            return new Result(null, requiredMinimumsMet, "criteria must be an array");
        }
        try {
            return new Result(readCriteriaArray(criteriaNode), requiredMinimumsMet, null);
        } catch (CriteriaShapeException invalid) {
            return new Result(null, requiredMinimumsMet, invalid.getMessage());
        }
    }

    private static List<RectifiedCriterion> readCriteriaArray(JsonNode criteriaNode) {
        List<RectifiedCriterion> result = new ArrayList<>(criteriaNode.size());
        for (JsonNode item : criteriaNode) {
            if (!item.isObject()) {
                throw new CriteriaShapeException("each criterion must be an object");
            }
            result.add(readCriterion(item));
        }
        String error = RectifiedCriterion.validateAll(result);
        if (error != null) {
            throw new CriteriaShapeException(error);
        }
        return List.copyOf(result);
    }

    private static RectifiedCriterion readCriterion(JsonNode item) {
        String criterionId = text(item, "criterion_id", true);
        RectifiedCriterion.Kind kind = readKind(item);
        String label = text(item, "label", false);
        boolean notApplicable = optionalBoolean(item, "not_applicable", false);
        BigDecimal weight = number(item, "weight", true);
        BigDecimal effectiveWeight = number(item, "effective_weight", false);
        BigDecimal score = number(item, "score", true);
        BigDecimal contribution = number(item, "contribution", true);
        BigDecimal minimum = number(item, "minimum", false);
        Boolean minimumMet = optionalBoolean(item, "minimum_met", null);
        Boolean capped = optionalBoolean(item, "capped", null);
        CriterionSource source = CriterionSource.fromStored(text(item, "source", false));
        return new RectifiedCriterion(
                kind, criterionId, label, weight, effectiveWeight, score, contribution,
                minimum, minimumMet, notApplicable, capped, source);
    }

    private static RectifiedCriterion.Kind readKind(JsonNode item) {
        String raw = text(item, "kind", false);
        if (raw == null) {
            return RectifiedCriterion.Kind.CRITERION;
        }
        for (RectifiedCriterion.Kind value : RectifiedCriterion.Kind.values()) {
            if (value.name().equals(raw)) {
                return value;
            }
        }
        throw new CriteriaShapeException("invalid kind: " + raw);
    }

    private static String text(JsonNode item, String name, boolean required) {
        JsonNode value = item.get(name);
        if (value == null || value.isNull()) {
            if (required) {
                throw new CriteriaShapeException(name + " must be non-blank text");
            }
            return null;
        }
        if (!value.isTextual() || (required && value.asText().isBlank())) {
            throw new CriteriaShapeException(name + " must be text");
        }
        return value.asText();
    }

    private static BigDecimal number(JsonNode item, String name, boolean required) {
        JsonNode value = item.get(name);
        if (value == null || value.isNull()) {
            if (required) {
                throw new CriteriaShapeException(name + " must be a number");
            }
            return null;
        }
        if (!value.isNumber()) {
            throw new CriteriaShapeException(name + " must be a number");
        }
        return value.decimalValue();
    }

    private static Boolean optionalBoolean(JsonNode item, String name, Boolean absent) {
        JsonNode value = item.get(name);
        if (value == null || value.isNull()) {
            return absent;
        }
        if (!value.isBoolean()) {
            throw new CriteriaShapeException(name + " must be a boolean");
        }
        return value.booleanValue();
    }

    /**
     * Parsed practical breakdown outcome.
     *
     * @param criteria parsed criterion list, or {@code null} when absent or invalid
     * @param requiredMinimumsMet parsed minimum constraint, or {@code null} when absent
     * @param validationError shape or range error message, or {@code null} when valid
     */
    record Result(
            List<RectifiedCriterion> criteria,
            Boolean requiredMinimumsMet,
            String validationError) {
    }

    /** Internal shape validation failure for optional practical criterion fields. */
    private static final class CriteriaShapeException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private CriteriaShapeException(String message) {
            super(message);
        }
    }
}
