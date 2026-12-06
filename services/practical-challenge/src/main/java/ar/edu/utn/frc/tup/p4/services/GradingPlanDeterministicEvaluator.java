package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationContext;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Evaluates only one selected criterion; never invokes the legacy block aggregator. */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanDeterministicEvaluator {
    /** Existing closed deterministic checks. */
    private final CriteriaCatalog catalog;
    /** Existing language-specific shared static analyzers. */
    private final StaticAnalyzerRegistry analyzers;

    /**
     * Measures one item using trusted frozen sources and correlated sandbox facts.
     * @param document original normalized plan, never current authoring state
     * @param itemId one claimed logical criterion
     * @param sources bounded original source snapshot
     * @param runner existing execution result, not a new sandbox dispatch
     * @return measurement or explicit unresolved/global compilation cause, never a fabricated zero
     */
    public Outcome evaluate(GradingPlanDocument document, String itemId, List<SourceFile> sources, RunnerResult runner) {
        var item = document.items().stream().filter(value -> value.itemId().equals(itemId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The selected item is not part of the original plan"));
        if (item.source() != GradingPlan.Source.DETERMINISTIC) {
            throw new IllegalArgumentException("The deterministic adapter cannot evaluate an LLM criterion");
        }
        if (runner == null) {
            return new Unavailable(Reason.EVIDENCE_UNAVAILABLE);
        }
        if (runner.hasCompilationError()) {
            return new Unavailable(Reason.NO_COMPILE);
        }
        try {
            return item.refType() == GradingPlanDocument.ReferenceType.CATALOG_CRITERION
                    ? criterion(document, item, sources) : dimension(document, item, sources, runner);
        } catch (RuntimeException | StackOverflowError failure) {
            // Only the type is logged: the message may quote submitted content.
            log.warn("GRADING_PLAN_ITEM_MEASUREMENT_FAILED itemId={} ({})", itemId, failure.getClass().getSimpleName());
            return new Unavailable(Reason.TECHNICAL_FAILURE);
        }
    }

    private Outcome criterion(GradingPlanDocument document, GradingPlanDocument.Item item, List<SourceFile> sources) {
        var check = catalog.find(item.refId()).orElse(null);
        if (check == null) {
            return new Unavailable(Reason.ADAPTER_UNAVAILABLE);
        }
        if (check.descriptor().supportFor(document.language(), document.applicabilityRevision()).applicability()
                == Applicability.NOT_APPLICABLE) {
            return new Unavailable(Reason.LANGUAGE_NOT_APPLICABLE);
        }
        var outcome = check.evaluate(new CheckInput(document.language(), sources, item.configuration().params()));
        return switch (outcome.status()) {
            case COMPLETED -> new Accepted(outcome.score(), GradingPlanStudentEvidence.of(outcome.evidence(),
                    outcome.totalFindings()));
            case NOT_APPLICABLE -> new NotApplicable(NotApplicable.Cause.NOTHING_TO_MEASURE);
            case ADVISORY_PENDING -> new Unavailable(Reason.TEACHER_CONFIRMATION_REQUIRED);
            case PENDING -> new Unavailable(Reason.TECHNICAL_FAILURE);
        };
    }

    private Outcome dimension(GradingPlanDocument document, GradingPlanDocument.Item item, List<SourceFile> sources,
            RunnerResult runner) {
        if (item.refType() != GradingPlanDocument.ReferenceType.DIMENSION) {
            return new Unavailable(Reason.ADAPTER_UNAVAILABLE);
        }
        if (DimensionType.CORRECTNESS.name().equals(item.refId())) {
            if (runner.getCorrectnessScore() == null && (!runner.isPerformanceApplicable() || runner.totalCount() == 0)) {
                return new Unavailable(Reason.EVIDENCE_UNAVAILABLE);
            }
            return new Accepted(new CorrectnessEvaluator().evaluate(EvaluationContext.builder().runnerResult(runner).build())
                    .getSubScore());
        }
        if (!Set.of("COMPLEXITY", "STYLE").contains(item.refId())) {
            return new Unavailable(Reason.ADAPTER_UNAVAILABLE);
        }
        var analyzer = analyzers.find(document.language()).orElse(null);
        if (analyzer == null) {
            return new Unavailable(Reason.ADAPTER_UNAVAILABLE);
        }
        Set<StyleCheck> checks = "STYLE".equals(item.refId()) ? styleChecks(item) : Set.of();
        var report = analyzer.analyze(sources, checks);
        return new Accepted("COMPLEXITY".equals(item.refId()) ? report.getComplexityScore() : report.getStyleScore());
    }

    private static Set<StyleCheck> styleChecks(GradingPlanDocument.Item item) {
        if (!(item.configuration().params().get("style_checks") instanceof List<?> values) || values.isEmpty()) {
            throw new IllegalArgumentException("The original style checks are required");
        }
        return values.stream().map(value -> StyleCheck.valueOf((String) value)).collect(Collectors.toUnmodifiableSet());
    }

    /** Internal adapter outcome, not an academic correction or HTTP response. */
    public sealed interface Outcome permits Accepted, NotApplicable, Unavailable { }

    /**
     * Original measurement without a local block or global weighting step.
     * @param score accepted measurement on the platform scale
     * @param evidence what the criterion found, worded for the student, or null when it found nothing to report
     */
    @SuppressWarnings({"PMD.NullAssignment", "PMD.UnusedAssignment"})
    public record Accepted(BigDecimal score, String evidence) implements Outcome {
        /**
         * Rejects invalid/missing scores rather than coercing them.
         */
        public Accepted {
            if (score == null || score.signum() < 0 || score.compareTo(BigDecimal.valueOf(GradingPlanLimits.MAX_SCORE)) > 0) {
                throw new IllegalArgumentException("An accepted deterministic score must be between 0 and 100");
            }
            evidence = evidence == null || evidence.isBlank() ? null : evidence;
        }

        /**
         * A measurement with nothing to report.
         * @param measured accepted measurement on the platform scale
         */
        public Accepted(BigDecimal measured) {
            this(measured, null);
        }

        @Override
        public String toString() {
            // The evidence is student text: it does not go to logs or plan reports.
            return "Accepted[score=" + score + "]";
        }
    }

    /**
     * The criterion has nothing to measure in this submission (for example no private member exists
     * for the dead code check): it leaves the calculation and its weight is redistributed. It is
     * never a score, so it carries only a bounded cause and none of the tool's free text.
     * @param cause bounded internal cause
     */
    public record NotApplicable(Cause cause) implements Outcome {
        /** Closed causes of a content based non-applicability. */
        public enum Cause {
            /** The submitted content declares nothing the criterion could measure. */
            NOTHING_TO_MEASURE
        }
    }

    /**
     * Unresolved measurement or a separate global compilation outcome.
     * @param reason bounded internal cause, never raw tool output
     */
    public record Unavailable(Reason reason) implements Outcome { }

    /** Closed causes for coordinator review/retry/global compilation handling. */
    public enum Reason {
        /** Correlated evidence has not been established. */
        EVIDENCE_UNAVAILABLE,
        /** Confirmed student compilation failure, not a score or infrastructure error. */
        NO_COMPILE,
        /** No adapter is available for this original item. */
        ADAPTER_UNAVAILABLE,
        /** The check declares no support for the plan language: a configuration error, not content. */
        LANGUAGE_NOT_APPLICABLE,
        /** Required teacher confirmation is not an accepted measurement. */
        TEACHER_CONFIRMATION_REQUIRED,
        /** Adapter failure is never a student zero. */
        TECHNICAL_FAILURE
    }
}
