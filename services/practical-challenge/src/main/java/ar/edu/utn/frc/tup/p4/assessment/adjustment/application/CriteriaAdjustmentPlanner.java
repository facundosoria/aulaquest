package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.Baseline;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.events.kafka.GradeRectifiedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the frozen baseline, validates edits against it, calculates the resulting snapshot, and
 * maps stored adjustments to {@link GradeRectifiedPayload} events.
 */
@SuppressWarnings("PMD.CommentSize")
final class CriteriaAdjustmentPlanner {

    private CriteriaAdjustmentPlanner() {
    }

    /**
     * Resolves the frozen baseline (preferring the latest criteria revision over the original baseline)
     * and computes the planned result for the command.
     *
     * @param attemptId owning attempt
     * @param correctionId announced original correction or plan run id
     * @param command validated structural command
     * @param adjustments repository to read the latest criteria revision
     * @param baselineProvider provider of frozen original baselines, or {@code null}
     * @return calculated result with updated {@code edited} flags and contributions
     */
    static CriterionGradeMath.Result resolveAndPlan(String attemptId, UUID correctionId, CriteriaCommand command,
            AttemptGradeAdjustmentRepository adjustments, GradeAdjustmentBaselineProvider baselineProvider) {
        String requestedField = requestedField(command);
        Optional<GradeAdjustment> latestCriteria = adjustments.findLatestCriteriaRevision(attemptId);
        if (latestCriteria.isPresent() && !latestCriteria.get().criteria().isEmpty()) {
            List<GradeAdjustmentCriterion> baselineRows = latestCriteria.get().criteria();
            GradeAdjustmentKind baselineKind = baselineRows.get(0).kind();
            EvaluationProfile profile = null;
            if (baselineKind == GradeAdjustmentKind.DIMENSION && command.dimensions() != null) {
                profile = resolveOriginal(attemptId, correctionId, baselineProvider)
                        .map(Baseline::profile)
                        .orElse(null);
            }
            return plan(command, baselineKind, baselineRows, profile);
        }

        Optional<Baseline> original = resolveOriginal(attemptId, correctionId, baselineProvider);
        if (original.isPresent() && !original.get().criteria().isEmpty()) {
            Baseline baseline = original.get();
            return plan(command, baseline.kind(), baseline.criteria(), baseline.profile());
        }
        throw new GradeAdjustmentCriteriaUnavailableException(
                "The attempt has no frozen criteria or dimensions to rectify.", requestedField);
    }

    private static Optional<Baseline> resolveOriginal(String attemptId, UUID correctionId,
            GradeAdjustmentBaselineProvider baselineProvider) {
        return baselineProvider == null ? Optional.empty() : baselineProvider.original(attemptId, correctionId);
    }

    private static String requestedField(CriteriaCommand command) {
        return command.criteria() != null
                ? CriteriaCommandValidator.CRITERIA_FIELD
                : CriteriaCommandValidator.DIMENSIONS_FIELD;
    }

    private static String requestedField(GradeAdjustmentKind kind) {
        return kind == GradeAdjustmentKind.CRITERION
                ? CriteriaCommandValidator.CRITERIA_FIELD
                : CriteriaCommandValidator.DIMENSIONS_FIELD;
    }

    /**
     * Validates the command's edits against the baseline rows and computes the new grade and snapshot.
     *
     * @param command validated structural command
     * @param baselineKind kind of the frozen baseline
     * @param baselineRows current baseline snapshot rows (from latest criteria revision or original)
     * @param profile frozen evaluation profile, required when {@code baselineKind} is {@code DIMENSION}
     * @return calculated result with updated {@code edited} flags and contributions
     */
    static CriterionGradeMath.Result plan(CriteriaCommand command, GradeAdjustmentKind baselineKind,
            List<GradeAdjustmentCriterion> baselineRows, EvaluationProfile profile) {
        GradeAdjustmentKind requestedKind = command.criteria() != null
                ? GradeAdjustmentKind.CRITERION
                : GradeAdjustmentKind.DIMENSION;
        if (requestedKind != baselineKind) {
            throw new GradeAdjustmentCriteriaUnavailableException(
                    "Requested " + requestedKind.name().toLowerCase(Locale.ROOT)
                            + " adjustment does not match attempt baseline kind " + baselineKind + ".",
                    requestedField(requestedKind));
        }
        if (baselineKind == GradeAdjustmentKind.DIMENSION && profile == null) {
            throw new GradeAdjustmentCriteriaUnavailableException(
                    "The attempt has no frozen evaluation profile to recalculate dimensions.",
                    CriteriaCommandValidator.DIMENSIONS_FIELD);
        }

        Map<String, GradeAdjustmentCriterion> baselineById = indexBaseline(baselineRows);
        List<Entry> entries = toEntries(command);
        GradeAdjustmentRules.ensureValid(validateAgainstBaseline(requestedKind, entries, baselineById));

        Map<String, BigDecimal> editedScores = new HashMap<>();
        for (Entry entry : entries) {
            editedScores.put(entry.id().strip(), entry.score());
        }

        List<GradeAdjustmentCriterion> updatedInput = applyEdits(baselineRows, editedScores);
        CriterionGradeMath.Result result = baselineKind == GradeAdjustmentKind.CRITERION
                ? CriterionGradeMath.calculate(updatedInput)
                : DimensionGradeMath.calculate(updatedInput, profile);

        if (result.criteria().stream().allMatch(GradeAdjustmentCriterion::notApplicable)) {
            throw new GradeAdjustmentCriteriaUnavailableException(
                    "The attempt has no applicable criteria to rectify.",
                    requestedField(requestedKind));
        }
        return result;
    }

    /**
     * Builds the {@code CHALLENGE_GRADE_RECTIFIED} payload from the persisted adjustment snapshot.
     *
     * @param adjustment the stored adjustment
     * @return the event payload
     */
    static GradeRectifiedPayload toPayload(GradeAdjustment adjustment) {
        BigDecimal previous = adjustment.previousQuality() == null ? null
                : adjustment.previousQuality().setScale(GradeAdjustmentRules.MAX_QUALITY_DECIMALS,
                        RoundingMode.HALF_UP);
        Boolean waived = adjustment.minimumsWaived() ? Boolean.TRUE : null;
        if (!adjustment.criteriaRevision()) {
            return new GradeRectifiedPayload(adjustment.attemptId(), adjustment.gradeRevision(), previous,
                    adjustment.quality(), adjustment.adjustmentId(), adjustment.reason(), adjustment.performedBy(),
                    adjustment.confirmedAt(), waived);
        }
        List<RectifiedCriterion> criteria = adjustment.criteria().stream()
                .filter(row -> !row.notApplicable())
                .map(RectifiedCriterion::from)
                .toList();
        return new GradeRectifiedPayload(adjustment.attemptId(), adjustment.gradeRevision(), previous,
                adjustment.quality(), adjustment.adjustmentId(), adjustment.reason(), adjustment.performedBy(),
                adjustment.confirmedAt(), waived, criteria, adjustment.requiredMinimumsMet());
    }

    private static Map<String, GradeAdjustmentCriterion> indexBaseline(List<GradeAdjustmentCriterion> rows) {
        Map<String, GradeAdjustmentCriterion> byId = new HashMap<>(rows.size());
        for (GradeAdjustmentCriterion row : rows) {
            byId.put(row.criterionId(), row);
        }
        return byId;
    }

    private static List<Entry> toEntries(CriteriaCommand command) {
        if (command.criteria() != null) {
            return command.criteria().stream().map(c -> new Entry(c.criterionId(), c.score())).toList();
        }
        return command.dimensions().stream().map(d -> new Entry(d.dimension(), d.score())).toList();
    }

    private static List<FieldIssue> validateAgainstBaseline(GradeAdjustmentKind kind, List<Entry> entries,
            Map<String, GradeAdjustmentCriterion> baselineById) {
        List<FieldIssue> issues = new ArrayList<>();
        String listField = kind == GradeAdjustmentKind.CRITERION
                ? CriteriaCommandValidator.CRITERIA_FIELD
                : CriteriaCommandValidator.DIMENSIONS_FIELD;
        String idField = kind == GradeAdjustmentKind.CRITERION
                ? CriteriaCommandValidator.CRITERION_ID_FIELD
                : CriteriaCommandValidator.DIMENSION_FIELD;
        for (int index = 0; index < entries.size(); index++) {
            String id = entries.get(index).id().strip();
            GradeAdjustmentCriterion target = baselineById.get(id);
            String field = listField + "[" + index + "]." + idField;
            if (kind == GradeAdjustmentKind.CRITERION) {
                if (target == null) {
                    issues.add(new FieldIssue(field, PracticalErrorCode.GRADE_ADJUSTMENT_CRITERION_UNKNOWN,
                            Map.of(idField, id)));
                } else if (!isEditable(target)) {
                    issues.add(new FieldIssue(field, PracticalErrorCode.GRADE_ADJUSTMENT_CRITERION_NOT_EDITABLE,
                            Map.of(idField, id)));
                }
            } else if (target == null || !isEditable(target)) {
                issues.add(new FieldIssue(field, PracticalErrorCode.GRADE_ADJUSTMENT_DIMENSION_NOT_EDITABLE,
                        Map.of(idField, id)));
            }
        }
        return issues;
    }

    private static boolean isEditable(GradeAdjustmentCriterion row) {
        return !row.notApplicable()
                && row.effectiveWeight() != null
                && row.effectiveWeight().compareTo(BigDecimal.ZERO) > 0;
    }

    private static List<GradeAdjustmentCriterion> applyEdits(List<GradeAdjustmentCriterion> baselineRows,
            Map<String, BigDecimal> editedScores) {
        List<GradeAdjustmentCriterion> updated = new ArrayList<>(baselineRows.size());
        for (GradeAdjustmentCriterion row : baselineRows) {
            BigDecimal newScore = editedScores.get(row.criterionId());
            if (newScore == null) {
                updated.add(withScoreAndEdited(row, row.score(), false));
            } else {
                boolean changed = row.score() == null || newScore.compareTo(row.score()) != 0;
                updated.add(withScoreAndEdited(row, newScore, changed));
            }
        }
        return updated;
    }

    private static GradeAdjustmentCriterion withScoreAndEdited(GradeAdjustmentCriterion row, BigDecimal score,
            boolean edited) {
        return new GradeAdjustmentCriterion(row.kind(), row.criterionId(), row.label(), row.weight(),
                row.effectiveWeight(), score, row.contribution(), row.minimum(), row.minimumMet(),
                row.notApplicable(), edited, row.source(), row.capped());
    }

    private record Entry(String id, BigDecimal score) {
    }
}
