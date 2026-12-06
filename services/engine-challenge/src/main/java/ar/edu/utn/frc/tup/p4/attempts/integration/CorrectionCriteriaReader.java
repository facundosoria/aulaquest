package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Reads the rubric criteria a practical correction publishes.
 *
 * <p>The correction and the original grading plan share this reader, so recovery and the
 * live event never disagree about a criterion. Identifiers and grade inputs are strict,
 * except the score of a criterion excluded from the grade; the fields that only explain the
 * criterion degrade instead of blocking the grade.
 */
@SuppressWarnings("PMD.CommentSize")
final class CorrectionCriteriaReader {

    /** Prefix of every rejection message of this reader. */
    private static final String PREFIX = "Correction criterion ";
    /** Identifier field of the correction criteria. */
    private static final String CRITERION_ID_FIELD = "criterion_id";
    /** Identifier field of the original grading plan items. */
    private static final String ITEM_ID_FIELD = "item_id";
    /** Field of one criterion label. */
    private static final String LABEL_FIELD = "label";
    /** Field of one public criterion description. */
    private static final String DESCRIPTION_FIELD = "description";
    /** Field of the criterion evaluation source. */
    private static final String SOURCE_FIELD = "source";
    /** Field of one criterion configured weight. */
    private static final String WEIGHT_FIELD = "weight";
    /** Field of the weight applied after redistribution. */
    private static final String EFFECTIVE_WEIGHT_FIELD = "effective_weight";
    /** Field reporting a criterion excluded from the grade. */
    private static final String NOT_APPLICABLE_FIELD = "not_applicable";
    /** Field of the minimum a criterion had to reach. */
    private static final String MINIMUM_FIELD = "minimum";
    /** Field reporting whether the criterion reached its minimum. */
    private static final String MINIMUM_MET_FIELD = "minimum_met";
    /** Field of one criterion score. */
    private static final String SCORE_FIELD = "score";
    /** Field of the published explanation of the criterion result. */
    private static final String FEEDBACK_FIELD = "feedback";
    /** Field of the guidance explaining how the criterion is scored. */
    private static final String SCORING_GUIDANCE_FIELD = "scoring_guidance";

    private CorrectionCriteriaReader() {
        // Static criterion reading only.
    }

    /**
     * Reads the criteria published with a correction event.
     *
     * @param declared declared criteria node
     * @return parsed criteria, empty when the array is empty
     */
    static List<CriterionScore> eventCriteria(JsonNode declared) {
        return eventCriteria(declared, null);
    }

    /**
     * Reads the criteria published with a correction event and attaches the correction language.
     *
     * @param declared declared criteria node
     * @param feedbackLanguage correction-level feedback language, or null
     * @return parsed criteria, empty when the array is empty
     */
    static List<CriterionScore> eventCriteria(JsonNode declared, String feedbackLanguage) {
        return read(declared, CRITERION_ID_FIELD, feedbackLanguage);
    }

    /**
     * Reads the criteria of an original grading plan.
     *
     * @param items declared plan items node
     * @return parsed criteria, empty when the array is empty
     */
    static List<CriterionScore> planCriteria(JsonNode items) {
        return read(items, ITEM_ID_FIELD, null);
    }

    private static List<CriterionScore> read(JsonNode declared, String identifierField, String feedbackLanguage) {
        if (!declared.isArray()) {
            throw new IllegalArgumentException("Correction criteria must be an array");
        }
        if (declared.isEmpty()) {
            return List.of();
        }
        List<CriterionScore> parsed = new ArrayList<>(declared.size());
        for (JsonNode criterion : declared) {
            if (!criterion.isObject()) {
                throw new IllegalArgumentException("Each correction criterion must be an object");
            }
            parsed.add(criterion(criterion, identifierField, feedbackLanguage));
        }
        return List.copyOf(parsed);
    }

    private static CriterionScore criterion(JsonNode node, String identifierField, String feedbackLanguage) {
        boolean notApplicable = optionalBoolean(node, NOT_APPLICABLE_FIELD, false);
        CriterionSource source = CriterionSource.fromStored(optionalText(node, SOURCE_FIELD));
        String criterionLanguage = source == CriterionSource.NON_DETERMINISTIC ? feedbackLanguage : null;
        return new CriterionScore(requiredText(node, identifierField),
                optionalText(node, LABEL_FIELD),
                requiredNumber(node, WEIGHT_FIELD), score(node, notApplicable),
                optionalText(node, DESCRIPTION_FIELD),
                source,
                optionalNumber(node, EFFECTIVE_WEIGHT_FIELD),
                notApplicable,
                optionalNumber(node, MINIMUM_FIELD),
                optionalBoolean(node, MINIMUM_MET_FIELD, null),
                optionalText(node, FEEDBACK_FIELD),
                optionalText(node, SCORING_GUIDANCE_FIELD),
                criterionLanguage);
    }

    /**
     * Reads the score of one criterion.
     *
     * <p>A criterion excluded from the grade has nothing to measure, so an original plan or a
     * correction may publish it without a score. It is never a zero either: its applied weight,
     * which is zero unless the payload publishes another one, keeps it out of the weighted total.
     * A gradeable criterion still requires a numeric score.
     *
     * @param criterion declared criterion node
     * @param notApplicable whether the criterion was excluded from the grade
     * @return the published score, or zero for an excluded criterion without a score
     */
    private static BigDecimal score(JsonNode criterion, boolean notApplicable) {
        BigDecimal declared = optionalNumber(criterion, SCORE_FIELD);
        if (declared != null) {
            return declared;
        }
        if (notApplicable) {
            return BigDecimal.ZERO;
        }
        throw new IllegalArgumentException(PREFIX + SCORE_FIELD + " must be a number");
    }

    private static String requiredText(JsonNode criterion, String name) {
        JsonNode value = criterion.path(name);
        if (!value.isTextual()) {
            throw new IllegalArgumentException(PREFIX + name + " must be text");
        }
        return value.asText();
    }

    private static String optionalText(JsonNode criterion, String name) {
        JsonNode value = criterion.path(name);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(PREFIX + name + " must be text");
        }
        return value.asText();
    }

    private static BigDecimal requiredNumber(JsonNode criterion, String name) {
        JsonNode value = criterion.path(name);
        if (!value.isNumber()) {
            throw new IllegalArgumentException(PREFIX + name + " must be a number");
        }
        return value.decimalValue();
    }

    private static BigDecimal optionalNumber(JsonNode criterion, String name) {
        JsonNode value = criterion.path(name);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isNumber()) {
            throw new IllegalArgumentException(PREFIX + name + " must be a number");
        }
        return value.decimalValue();
    }

    private static Boolean optionalBoolean(JsonNode criterion, String name, Boolean absent) {
        JsonNode value = criterion.path(name);
        if (value.isMissingNode() || value.isNull()) {
            return absent;
        }
        if (!value.isBoolean()) {
            throw new IllegalArgumentException(PREFIX + name + " must be a boolean");
        }
        return value.asBoolean();
    }
}
