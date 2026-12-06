package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/** Translates event and recovery rubric payloads into the same correction facts. */
public final class PracticalCorrectionFacts {
    /** Reports differences between provider and rubric quality. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PracticalCorrectionFacts.class);
    /** Graded correction status of the shared correction contract. */
    private static final String COMPLETED = "COMPLETED";
    /** Payload field carrying the practical rubric breakdown. */
    private static final String CRITERIA_FIELD = "criteria";
    /** Payload field carrying the correction-level feedback language. */
    private static final String FEEDBACK_LANGUAGE_FIELD = "feedback_language";
    /** Maximum length accepted for {@code feedback_language} (VARCHAR(16)). */
    private static final int MAX_FEEDBACK_LANGUAGE_LENGTH = 16;
    /** Supported presentation languages for non-deterministic feedback. */
    private static final Set<String> SUPPORTED_FEEDBACK_LANGUAGES = Set.of("es", "en", "pt");
    /** Reported-quality difference that warrants a warning. */
    private static final BigDecimal QUALITY_TOLERANCE = new BigDecimal("0.01");
    /** Maximum completed-correction grade accepted from the corrector. */
    private static final BigDecimal MAX_CORRECTION_SCORE = BigDecimal.valueOf(100);
    /** Maximum decimals accepted in a reported grade. */
    private static final int MAX_CORRECTION_SCORE_SCALE = 2;

    private PracticalCorrectionFacts() {
        // Static correction translation only.
    }

    /** Reads one provider correction without changing legacy fallback behavior.
     * @param attemptId attempt identity for mismatch logs
     * @param payload correction payload
     * @param challengeType provider's challenge type
     * @param correction provider grade, reference and original constraint
     * @return correction fact, including a practical breakdown when present
     */
    public static CorrectionFact readEvent(UUID attemptId, JsonNode payload,
            ChallengeType challengeType, CorrectionFact correction) {
        List<CriterionScore> criteria = correctionCriteria(attemptId, payload, challengeType, correction.status());
        return withCriteria(attemptId, correction, criteria);
    }

    /** Reads the original global plan returned by practical correction recovery.
     * @param attemptId correction owner
     * @param plan original grading_plan projection, absent for legacy
     * @param correction provider's original correction
     * @return correction with its validated original breakdown
     */
    public static CorrectionFact readPlan(UUID attemptId, JsonNode plan, CorrectionFact correction) {
        if (!COMPLETED.equals(correction.status()) || plan == null || plan.isNull()) {
            return correction;
        }
        if (!plan.isObject() || !plan.path("items").isArray() || plan.path("items").isEmpty()) {
            throw new IllegalArgumentException("Completed grading plan needs a nonempty items array");
        }
        if (correction.requiredMinimumsMet() == null) {
            throw new IllegalArgumentException("Completed grading plan needs an explicit minimum constraint");
        }
        return withCriteria(attemptId, correction, CorrectionCriteriaReader.planCriteria(plan.path("items")));
    }

    private static CorrectionFact withCriteria(UUID attemptId, CorrectionFact correction, List<CriterionScore> criteria) {
        return new CorrectionFact(correction.status(), qualityWithCriteria(attemptId, correction.quality(), criteria),
                correction.correctionId(), correction.gradeRevision(), correction.requiredMinimumsMet(), criteria);
    }

    /** Reads the optional breakdown of a completed practical correction.
     * @param attemptId attempt identity for warning logs
     * @param payload correction payload
     * @param challengeType provider's challenge type
     * @param status correction status
     * @return parsed criteria, empty when absent or not applicable
     */
    private static List<CriterionScore> correctionCriteria(
            UUID attemptId, JsonNode payload, ChallengeType challengeType, String status) {
        JsonNode declared = payload.path(CRITERIA_FIELD);
        if (challengeType != ChallengeType.PRACTICAL || !COMPLETED.equals(status)
                || declared.isMissingNode() || declared.isNull()) {
            return List.of();
        }
        return CorrectionCriteriaReader.eventCriteria(declared, feedbackLanguage(attemptId, payload));
    }

    /** Reads and normalizes the optional presentation-only feedback language.
     * @param attemptId attempt identity for warning logs
     * @param payload correction payload
     * @return {@code es}, {@code en}, or {@code pt}, or null when absent/invalid
     */
    private static String feedbackLanguage(UUID attemptId, JsonNode payload) {
        JsonNode value = payload.path(FEEDBACK_LANGUAGE_FIELD);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            LOGGER.warn("CHALLENGE_CORRECTED_INVALID_FEEDBACK_LANGUAGE attemptId={} reason=non-text nodeType={}",
                    attemptId, value.getNodeType());
            return null;
        }
        String raw = value.asText();
        if (raw.length() > MAX_FEEDBACK_LANGUAGE_LENGTH) {
            LOGGER.warn("CHALLENGE_CORRECTED_INVALID_FEEDBACK_LANGUAGE attemptId={} reason=oversized length={}",
                    attemptId, raw.length());
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_FEEDBACK_LANGUAGES.contains(normalized)) {
            LOGGER.warn("CHALLENGE_CORRECTED_INVALID_FEEDBACK_LANGUAGE attemptId={} reason=unsupported length={}",
                    attemptId, raw.length());
            return null;
        }
        return normalized;
    }

    /** Recalculates quality without inventing a missing provider grade.
     * @param attemptId attempt identity for mismatch logs
     * @param reported provider grade
     * @param criteria optional rubric breakdown
     * @return grade to apply
     */
    private static BigDecimal qualityWithCriteria(UUID attemptId, BigDecimal reported, List<CriterionScore> criteria) {
        if (criteria.isEmpty()) {
            return reported;
        }
        if (reported != null && !isValidCompletedQuality(reported)) {
            throw new IllegalArgumentException("Completed practical correction needs a valid score");
        }
        BigDecimal weighted = CriterionScore.weightedScore(criteria);
        if (reported == null) {
            return null;
        }
        if (reported.subtract(weighted).abs().compareTo(QUALITY_TOLERANCE) > 0) {
            LOGGER.warn("CHALLENGE_CORRECTED_QUALITY_MISMATCH attemptId={} reported={} calculated={}",
                    attemptId, reported, weighted);
        }
        return weighted;
    }

    /** Validates provider quality before replacing it with rubric quality.
     * @param quality provider grade
     * @return whether the grade satisfies the existing correction contract
     */
    private static boolean isValidCompletedQuality(BigDecimal quality) {
        return quality.compareTo(BigDecimal.ZERO) >= 0
                && quality.compareTo(MAX_CORRECTION_SCORE) <= 0
                && quality.stripTrailingZeros().scale() <= MAX_CORRECTION_SCORE_SCALE;
    }
}
