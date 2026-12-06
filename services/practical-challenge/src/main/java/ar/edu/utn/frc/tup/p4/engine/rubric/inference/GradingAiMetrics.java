package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.Set;
import java.util.function.Consumer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Optional, bounded, best-effort counters of the AI grading resilience; never a source of truth.
 *
 * <p>Every tag takes its value from a closed set; anything outside it is counted as {@link #OTHER}, so a
 * peer answer can never create meters without bound.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public class GradingAiMetrics {

    /** Tag value for anything outside the closed sets. */
    public static final String OTHER = "OTHER";

    /** Reasons for which a plan inference is sent again. */
    public static final Set<String> RETRY_REASONS = Set.of("INVALID_RESPONSE", "PROVIDER_ERROR", "PEER_FAILED",
            "SCHEMA_INVALID", "OUTPUT_TRUNCATED", "OUTCOME_UNKNOWN", "REVIEW_FAILED", "FEEDBACK_REJECTED",
            "AI_UNAVAILABLE", "BACKGROUND");

    /** Normalizations the tolerant reader applies instead of rejecting an answer: the names of the reader's own enum. */
    public static final Set<String> NORMALIZATION_RULES = java.util.Arrays.stream(
            GradingOutputNormalizer.Normalization.values()).map(Enum::name)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Violations a rejected feedback can be sent back with. */
    public static final Set<String> VIOLATIONS = Set.of("SOLUTION", "PRIVATE_GUIDANCE", "INVENTED_REFERENCE",
            "CONTRADICTED_CLAIM", "UNSAFE_TEXT", "REJECTED");

    /**
     * Receipt reason of an organization grading in a course whose teacher never activated a key. It is not a
     * fallback: nothing failed, so it is neither counted nor shown as one.
     */
    public static final String NO_TEACHER_KEY = "NO_TEACHER_KEY";

    /** Reasons the organization key graded instead of the teacher one because the teacher key could not be used. */
    public static final Set<String> FALLBACK_REASONS = Set.of("TEACHER_KEY_REJECTED", "TEACHER_KEY_UNAVAILABLE",
            "TEACHER_KEY_SUSPENDED", "TEACHER_KEY_NOT_ALLOWED");

    /** Counter of inferences sent again. */
    private static final String RETRIES = "grading.ai.retries";
    /** Counter of provisional grades published. */
    private static final String PROVISIONAL = "grading.ai.provisional.published";
    /** Counter of grades rectified after a late AI answer. */
    private static final String RECTIFIED = "grading.ai.rectified";
    /** Counter of tolerant-reader normalizations. */
    private static final String NORMALIZATIONS = "grading.ai.normalizations";
    /** Counter of rejected feedbacks sent back to the model. */
    private static final String FEEDBACK_CORRECTIONS = "grading.ai.feedback.corrections";
    /** Counter of organization-key fallbacks. */
    private static final String FALLBACKS = "grading.ai.teacher.key.fallbacks";

    /** Optional registry, following the other bounded meter catalogs. */
    private final ObjectProvider<MeterRegistry> registry;

    /**
     * Creates the optional bounded meter catalog.
     * @param meters optional registry
     */
    public GradingAiMetrics(ObjectProvider<MeterRegistry> meters) {
        this.registry = meters;
    }

    /**
     * Counts a plan inference that is sent again.
     * @param reason why it is sent again; a value outside {@link #RETRY_REASONS} counts as {@link #OTHER}
     */
    public void retried(String reason) {
        count(RETRIES, "reason", bounded(reason, RETRY_REASONS));
    }

    /** Counts a provisional grade published while an AI criterion is pending. */
    public void provisionalPublished() {
        safely(meters -> meters.counter(PROVISIONAL).increment());
    }

    /** Counts a published grade rectified after the AI answered late. */
    public void rectified() {
        safely(meters -> meters.counter(RECTIFIED).increment());
    }

    /**
     * Counts a normalization the tolerant reader applied.
     * @param rule rule applied; a value outside {@link #NORMALIZATION_RULES} counts as {@link #OTHER}
     */
    public void normalized(String rule) {
        count(NORMALIZATIONS, "rule", bounded(rule, NORMALIZATION_RULES));
    }

    /**
     * Counts a rejected feedback sent back to the model.
     * @param violation violation named by the review; a value outside {@link #VIOLATIONS} counts as REJECTED
     */
    public void feedbackCorrected(String violation) {
        count(FEEDBACK_CORRECTIONS, "violation", VIOLATIONS.contains(violation) ? violation : "REJECTED");
    }

    /**
     * Counts a grading done with the organization key because the teacher key could not be used.
     * @param reason fallback reason; a value outside {@link #FALLBACK_REASONS} counts as {@link #OTHER}
     */
    public void teacherKeyFallback(String reason) {
        count(FALLBACKS, "reason", bounded(reason, FALLBACK_REASONS));
    }

    /**
     * Tells whether a receipt reason records a real fallback to the organization key.
     * @param reason fallback reason of a receipt, possibly null
     * @return true for a reason other than {@link #NO_TEACHER_KEY}
     */
    public static boolean isRealFallback(String reason) {
        return reason != null && !NO_TEACHER_KEY.equals(reason);
    }

    private static String bounded(String value, Set<String> allowed) {
        return value != null && allowed.contains(value) ? value : OTHER;
    }

    private void count(String name, String tag, String value) {
        safely(meters -> meters.counter(name, tag, value).increment());
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void safely(Consumer<MeterRegistry> action) {
        try {
            registry.ifAvailable(action);
        } catch (RuntimeException ignored) {
            // Observability must never change a grading outcome.
        }
    }
}
