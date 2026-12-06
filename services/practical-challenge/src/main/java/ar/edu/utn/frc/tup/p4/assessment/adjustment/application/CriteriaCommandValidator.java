package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Structural and format validator for {@link CriteriaCommand} requests before acquiring any database lock.
 */
@SuppressWarnings("PMD.CommentSize")
final class CriteriaCommandValidator {

    /** Wire name of the criteria list field. */
    static final String CRITERIA_FIELD = "criteria";
    /** Wire name of the dimensions list field. */
    static final String DIMENSIONS_FIELD = "dimensions";
    /** Wire name of the expected revision field. */
    static final String EXPECTED_REVISION_FIELD = "expected_revision";
    /** Wire name of the criterion identifier property. */
    static final String CRITERION_ID_FIELD = "criterion_id";
    /** Wire name of the dimension identifier property. */
    static final String DIMENSION_FIELD = "dimension";
    /** Wire name of the score property. */
    static final String SCORE_FIELD = "score";
    /** Minimum allowed revision number. */
    private static final int MIN_REVISION = 1;
    /** Param key for minimum bound. */
    private static final String MIN_PARAM = "min";
    /** Param key for maximum bound. */
    private static final String MAX_PARAM = "max";

    private CriteriaCommandValidator() {
    }

    /**
     * Validates structural and format rules of a {@link CriteriaCommand}.
     *
     * @param command the incoming criteria or dimension adjustment command
     * @return list of field issues, empty when structurally valid
     */
    static List<FieldIssue> structureIssues(CriteriaCommand command) {
        List<FieldIssue> issues = new ArrayList<>();
        if (command.quality() != null) {
            issues.add(new FieldIssue(GradeAdjustmentRules.QUALITY, PracticalErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of()));
        }
        validateExpectedRevision(command.expectedRevision(), issues);
        validateMandatoryReason(command.reason(), issues);

        boolean hasCriteria = command.criteria() != null;
        boolean hasDimensions = command.dimensions() != null;
        if (hasCriteria && hasDimensions) {
            issues.add(new FieldIssue(CRITERIA_FIELD, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
            issues.add(new FieldIssue(DIMENSIONS_FIELD, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
            return issues;
        }
        if (!hasCriteria && !hasDimensions) {
            issues.add(new FieldIssue(CRITERIA_FIELD, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
            return issues;
        }
        if (hasCriteria) {
            validateEntries(CRITERIA_FIELD, CRITERION_ID_FIELD,
                    command.criteria().stream().map(e -> e == null ? null : new Entry(e.criterionId(), e.score()))
                            .toList(),
                    issues);
        } else if (hasDimensions) {
            validateEntries(DIMENSIONS_FIELD, DIMENSION_FIELD,
                    command.dimensions().stream().map(e -> e == null ? null : new Entry(e.dimension(), e.score()))
                            .toList(),
                    issues);
        }
        return issues;
    }

    private static void validateExpectedRevision(Integer expectedRevision, List<FieldIssue> issues) {
        if (expectedRevision == null) {
            issues.add(new FieldIssue(EXPECTED_REVISION_FIELD, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (expectedRevision < MIN_REVISION) {
            issues.add(new FieldIssue(EXPECTED_REVISION_FIELD, PracticalErrorCode.VALIDATION_OUT_OF_RANGE,
                    Map.of(MIN_PARAM, MIN_REVISION)));
        }
    }

    private static void validateMandatoryReason(String reason, List<FieldIssue> issues) {
        if (reason == null || reason.isBlank()) {
            issues.add(new FieldIssue(GradeAdjustmentRules.REASON, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
            return;
        }
        String stripped = reason.strip();
        if (stripped.codePointCount(0, stripped.length()) > GradeAdjustmentRules.MAX_REASON_LENGTH) {
            issues.add(new FieldIssue(GradeAdjustmentRules.REASON, PracticalErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_PARAM, GradeAdjustmentRules.MAX_REASON_LENGTH)));
        }
    }

    private static void validateEntries(String listField, String idField, List<Entry> entries,
            List<FieldIssue> issues) {
        if (entries.isEmpty()) {
            issues.add(new FieldIssue(listField, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
            return;
        }
        Set<String> seenIds = new HashSet<>();
        for (int index = 0; index < entries.size(); index++) {
            Entry entry = entries.get(index);
            String prefix = listField + "[" + index + "]";
            if (entry == null) {
                issues.add(new FieldIssue(prefix, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
                continue;
            }
            validateEntryId(prefix + "." + idField, idField, entry.id(), seenIds, issues);
            validateEntryScore(prefix + "." + SCORE_FIELD, entry.score(), issues);
        }
    }

    private static void validateEntryId(String field, String idParamKey, String rawId, Set<String> seenIds,
            List<FieldIssue> issues) {
        if (rawId == null || rawId.isBlank()) {
            issues.add(new FieldIssue(field, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
            return;
        }
        String normalized = rawId.strip();
        if (!seenIds.add(normalized)) {
            issues.add(new FieldIssue(field, PracticalErrorCode.VALIDATION_DUPLICATE, Map.of(idParamKey, normalized)));
        }
    }

    private static void validateEntryScore(String field, BigDecimal score, List<FieldIssue> issues) {
        if (score == null) {
            issues.add(new FieldIssue(field, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (score.compareTo(GradeAdjustmentRules.MIN_QUALITY) < 0
                || score.compareTo(GradeAdjustmentRules.MAX_QUALITY) > 0) {
            issues.add(new FieldIssue(field, PracticalErrorCode.GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE,
                    Map.of(MIN_PARAM, GradeAdjustmentRules.MIN_QUALITY,
                            MAX_PARAM, GradeAdjustmentRules.MAX_QUALITY)));
        } else if (score.stripTrailingZeros().scale() > GradeAdjustmentRules.MAX_QUALITY_DECIMALS) {
            issues.add(new FieldIssue(field, PracticalErrorCode.GRADE_ADJUSTMENT_SCORE_PRECISION,
                    Map.of(MAX_PARAM, GradeAdjustmentRules.MAX_QUALITY_DECIMALS)));
        }
    }

    private record Entry(String id, BigDecimal score) {
    }
}
