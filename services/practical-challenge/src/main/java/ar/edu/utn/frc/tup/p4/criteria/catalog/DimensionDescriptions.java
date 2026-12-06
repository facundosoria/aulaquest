package ar.edu.utn.frc.tup.p4.criteria.catalog;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Composes the sentence shown next to a dimension: what it measures, how it counts and, when the
 * stored rubric says so, the fact that it does not count at all. It reads the same bundles as the
 * criterion descriptors, so the three supported languages stay covered.
 */
@SuppressWarnings("PMD.CommentSize")
public final class DimensionDescriptions {

    /** Key of the note that explains the real correctness minimum of the rubric. */
    private static final String CORRECTNESS_MINIMUM_KEY = "dimension.CORRECTNESS.minimum_note";

    /** Key of the note that lists the style criteria the rubric evaluated. */
    private static final String STYLE_CHECKS_KEY = "dimension.STYLE.checks_note";

    /** Key of the note that explains that the reported complexity is an average per function. */
    private static final String COMPLEXITY_METRIC_KEY = "dimension.COMPLEXITY.metric_note";

    /** Key of the note that explains a dimension the rubric weighs zero. */
    private static final String WEIGHT_ZERO_KEY = "dimension.weight_zero_note";

    private DimensionDescriptions() {
    }

    /**
     * Builds the description of one dimension.
     * @param dimension the dimension, may be null
     * @param rubric the stored rubric of the correction, may be null
     * @param language raw {@code Accept-Language} header or language tag, null for Spanish
     * @return the localized description, or null when there is no dimension
     */
    public static String describe(DimensionType dimension, CorrectionRubricResponse rubric, String language) {
        return describe(dimension, null, rubric, language);
    }

    /**
     * Builds the description of one dimension, using the weight it actually carries in the answer.
     * @param dimension the dimension, may be null
     * @param effectiveWeight the weight applied to the dimension, null when the answer does not say
     * @param rubric the stored rubric of the correction, may be null
     * @param language raw {@code Accept-Language} header or language tag, null for Spanish
     * @return the localized description, or null when there is no dimension
     */
    public static String describe(DimensionType dimension, BigDecimal effectiveWeight, CorrectionRubricResponse rubric,
            String language) {
        if (dimension == null) {
            return null;
        }
        List<String> notes = new ArrayList<>();
        addCorrectnessMinimum(dimension, rubric, language, notes);
        addStyleChecks(dimension, rubric, language, notes);
        if (dimension == DimensionType.COMPLEXITY) {
            notes.add(CriterionDescriptorMessages.message(COMPLEXITY_METRIC_KEY, language));
        }
        Integer rubricWeight = weightOf(dimension, rubric);
        boolean weighsZero = effectiveWeight != null ? effectiveWeight.signum() == 0 : isZero(rubricWeight);
        if (weighsZero) {
            notes.add(CriterionDescriptorMessages.message(WEIGHT_ZERO_KEY, language));
        }
        String base = CriterionDescriptorMessages.dimensionDescription(dimension.name(), language);
        return notes.isEmpty() ? base : base + " " + String.join(" ", notes);
    }

    private static void addCorrectnessMinimum(DimensionType dimension, CorrectionRubricResponse rubric,
            String language, List<String> notes) {
        if (dimension != DimensionType.CORRECTNESS || rubric == null || rubric.correctnessThreshold() == null) {
            return;
        }
        notes.add(CriterionDescriptorMessages.message(CORRECTNESS_MINIMUM_KEY, language,
                percentage(rubric.correctnessThreshold())));
    }

    private static void addStyleChecks(DimensionType dimension, CorrectionRubricResponse rubric,
            String language, List<String> notes) {
        if (dimension != DimensionType.STYLE || rubric == null || rubric.styleChecks() == null
                || rubric.styleChecks().isEmpty()) {
            return;
        }
        String checks = rubric.styleChecks().stream()
                .map(check -> CriterionDescriptorMessages.styleCheckDescription(check, language))
                .collect(Collectors.joining("; "));
        notes.add(CriterionDescriptorMessages.message(STYLE_CHECKS_KEY, language, checks));
    }

    private static Integer weightOf(DimensionType dimension, CorrectionRubricResponse rubric) {
        if (rubric == null || rubric.weights() == null) {
            return null;
        }
        var weights = rubric.weights();
        return switch (dimension) {
            case CORRECTNESS -> weights.correctness();
            case PERFORMANCE -> weights.performance();
            case COMPLEXITY -> weights.complexity();
            case STYLE -> weights.style();
            case CUSTOM_CRITERIA -> weights.customCriteria();
        };
    }

    private static boolean isZero(Integer weight) {
        return weight != null && weight == 0;
    }

    private static String percentage(Double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString() + "%";
    }
}
