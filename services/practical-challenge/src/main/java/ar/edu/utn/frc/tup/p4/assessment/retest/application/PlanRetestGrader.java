package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.PlanRetestEvidenceRecorder.Entry;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.AiReinference;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.PlanRunItem;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingExecutionEvidenceReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest.ExecutionEvidence;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTypeGate;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.services.GradingPlanRunService;
import ar.edu.utn.frc.tup.p4.services.GradingPlanRunService.RetestSeed;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Computes the grade a retest would give to an attempt graded by a global plan, and decides whether the AI
 * criteria of that plan have to be scored again.
 *
 * <p>With the policy {@code KEEP} it asks the AI evaluator for nothing: every deterministic criterion takes the
 * measurement of the retest run, and every criterion the AI evaluator scored keeps the score it was given when
 * the original grade was published. The weighted sum is the one of the original grading
 * ({@link GradingPlanCalculator}), over the same plan document, so the weights and the redistribution of a
 * criterion with nothing to measure are exactly the original ones.
 *
 * <p>With the policy {@code REINFER_CHANGED} the AI criteria are scored again, and only when the sandbox facts of
 * the retest differ from the ones the AI evaluator was shown the first time: the files, the statement and the
 * rubric are frozen, so those facts are all that can change what it sees. The spend waits for a professor, who
 * authorizes it for the batch; then a retest run of the plan ({@link GradingPlanRunService#startRetest}) scores
 * the criteria through the same ledger, tiers, budget and safety review as the original grading, and the grade
 * its criteria compute is the proposal.
 *
 * <p>A criterion that cannot be resolved, on either side, makes the whole grade unavailable: a missing
 * measurement is never turned into a zero.
 */
@Slf4j
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidCatchingGenericException"})
public class PlanRetestGrader {

    /** Codec of the plan document and of the stored measurements. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Shape of the stored measurements. */
    private static final TypeReference<Map<String, Entry>> MEASUREMENTS = new TypeReference<>() { };

    /** Persistence of the plan, its original run and the measurements. */
    private final RetestRepository retests;

    /** The durable run of the plan, which also owns the retest runs. */
    private final GradingPlanRunService runs;

    /** Facts the AI evaluator was shown for the original submission. */
    private final ObjectProvider<GradingExecutionEvidenceReader> originalFacts;

    /** Time source for the instant of an authorization. */
    private final Clock clock;

    /**
     * Creates the grader.
     * @param retestRepository persistence of the plan, its original run and the measurements
     * @param runService the durable run of the plan
     * @param originalFactsReader facts the AI evaluator was shown for the original submission
     * @param timeSource time source
     */
    public PlanRetestGrader(RetestRepository retestRepository, GradingPlanRunService runService,
            ObjectProvider<GradingExecutionEvidenceReader> originalFactsReader, Clock timeSource) {
        this.retests = retestRepository;
        this.runs = runService;
        this.originalFacts = originalFactsReader;
        this.clock = timeSource;
    }

    /**
     * Gives an attempt graded by a plan the grade a retest proposes, and says where the reinference of its AI
     * criteria stands. Everything is read from stored facts, so it needs no state of its own.
     * @param policy what the batch decided about the AI criteria
     * @param view the item as stored
     * @return the same item, with the plan grade when it applies and can be computed
     */
    public RetestItemView assess(RetestLlmPolicy policy, RetestItemView view) {
        RetestItem item = view.item();
        if (item.gradingKind() != RetestGradingKind.PLAN || view.regradeStatus() != RegradeStatus.COMPLETED
                || item.regradeId() == null) {
            return view;
        }
        if (policy != RetestLlmPolicy.REINFER_CHANGED) {
            return kept(view);
        }
        if (item.planRunId() != null) {
            return progressOf(view);
        }
        OptionalInt calls = pendingCalls(item.attemptId(), item.regradeId());
        if (calls.isEmpty() || calls.getAsInt() == 0) {
            return kept(view);
        }
        // The published grade of the plan is never the proposal while the AI evaluator has to score its criteria
        // again: it was computed with the scores the spend would replace.
        return view.withPlanQuality(null)
                .withAi(new AiReinference(AiReinference.State.AWAITING_AUTHORIZATION, calls.getAsInt()));
    }

    /**
     * Authorizes the spend of the reinference of an item and starts the run that scores its AI criteria.
     * @param view the item, which must wait for the authorization
     * @param authorizedBy the professor who authorizes the spend
     * @return true when the run was started (or already existed), false when the criteria cannot be scored again
     */
    public boolean authorize(RetestItemView view, String authorizedBy) {
        RetestItem item = view.item();
        try {
            var facts = retests.findPlanFacts(item.attemptId());
            var measured = retests.findPlanEvidence(item.regradeId()).map(PlanRetestGrader::measurementsOf);
            if (facts.isEmpty() || measured.isEmpty()) {
                return false;
            }
            GradingPlanDocument document = JSON.readValue(facts.get().documentContent(), GradingPlanDocument.class);
            List<RetestSeed> seeds = seedsOf(document, measured.get(), originalOf(facts.get().runId()));
            if (seeds.size() != document.items().size()) {
                return false;
            }
            UUID run = runs.startRetest(facts.get().runId(), item.regradeId(), seeds, clock.instant());
            retests.markAiAuthorized(item.itemId(), run, authorizedBy, clock.instant());
            return true;
        } catch (RuntimeException failure) {
            log.warn("The reinference of attempt {} could not be started: {}", item.attemptId(),
                    failure.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Computes the grade of a retest run with the AI scores of the original grade.
     * @param attemptId the attempt that was run again
     * @param regradeId the re-correction that holds the measurements of the run
     * @return the grade, or empty when the plan, the original scores or the measurements are not all there
     */
    public Optional<BigDecimal> grade(String attemptId, UUID regradeId) {
        try {
            var facts = retests.findPlanFacts(attemptId);
            var evidence = retests.findPlanEvidence(regradeId);
            if (facts.isEmpty() || evidence.isEmpty()) {
                return Optional.empty();
            }
            GradingPlanDocument document = JSON.readValue(facts.get().documentContent(), GradingPlanDocument.class);
            Map<String, Entry> measured = measurementsOf(evidence.get());
            Map<String, PlanRunItem> original = originalOf(facts.get().runId());
            List<GradingPlanItemResult> results = new ArrayList<>();
            for (GradingPlanDocument.Item item : document.items()) {
                Optional<GradingPlanItemResult> result = item.source() == GradingPlan.Source.DETERMINISTIC
                        ? fromMeasurement(item.itemId(), measured.get(item.itemId()))
                        : fromOriginal(item.itemId(), original.get(item.itemId()));
                if (result.isEmpty()) {
                    return Optional.empty();
                }
                results.add(result.get());
            }
            Boolean typeGate = retests.findPlanEvidenceTypeGate(regradeId).orElse(null);
            return new GradingPlanCalculator().calculate(document.policy(), results)
                    .map(calculated -> GradingPlanTypeGate.apply(calculated, typeGate).effective().automaticGrade());
        } catch (RuntimeException failure) {
            log.warn("The plan grade of the retest of attempt {} could not be computed: {}", attemptId,
                    failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private RetestItemView kept(RetestItemView view) {
        return grade(view.item().attemptId(), view.item().regradeId()).map(view::withPlanQuality).orElse(view);
    }

    private RetestItemView progressOf(RetestItemView view) {
        int calls = llmCriteria(view.item().attemptId()).size();
        var progress = runs.retestProgress(view.item().planRunId());
        if (progress.state() == GradingPlanRunEntity.State.READY_TO_PUBLISH && progress.grade().isPresent()) {
            Boolean typeGate = retests.findPlanEvidenceTypeGate(view.item().regradeId()).orElse(null);
            return view.withPlanQuality(GradingPlanTypeGate.effectiveGrade(progress.grade().get(), typeGate))
                    .withAi(new AiReinference(AiReinference.State.READY, calls));
        }
        boolean working = progress.state() == GradingPlanRunEntity.State.WAITING
                || progress.state() == GradingPlanRunEntity.State.RUNNING;
        return view.withAi(new AiReinference(working ? AiReinference.State.RUNNING
                : AiReinference.State.UNAVAILABLE, calls));
    }

    /**
     * Counts the calls the reinference takes, or none when the AI evaluator would be shown what it was shown.
     * @param attemptId the attempt
     * @param regradeId the re-correction
     * @return the calls, or empty when the facts of either side cannot be read, in which case the grade is kept
     */
    private OptionalInt pendingCalls(String attemptId, UUID regradeId) {
        var retested = retests.findSandboxFacts(regradeId);
        var reader = originalFacts.getIfAvailable();
        if (retested.isEmpty() || reader == null) {
            return OptionalInt.empty();
        }
        boolean changed;
        try {
            changed = differs(reader.read(attemptId), retested.get().facts());
        } catch (RuntimeException unreadable) {
            changed = true;
        }
        return OptionalInt.of(changed ? llmCriteria(attemptId).size() : 0);
    }

    private static boolean differs(ExecutionEvidence original, RetestRepository.SandboxFacts retested) {
        return original.testsTotal() != retested.total() || original.caseOutcomesPassed() != retested.passed()
                || original.caseOutcomesTimedOut() != retested.timedOut();
    }

    /**
     * The most calls to the AI evaluator a reinference of an attempt graded by a plan could take: one per AI
     * criterion its original grade scored. It is the ceiling the professor sees before asking for a batch.
     * @param attemptId the attempt
     * @return the calls, zero when the attempt has no plan or no AI criterion
     */
    public int maxAiCalls(String attemptId) {
        return llmCriteria(attemptId).size();
    }

    /**
     * Lists the AI criteria of the original grade that were scored, which are the ones a reinference scores again.
     * @param attemptId the attempt
     * @return the identifiers of those criteria
     */
    private List<String> llmCriteria(String attemptId) {
        try {
            var facts = retests.findPlanFacts(attemptId);
            if (facts.isEmpty()) {
                return List.of();
            }
            GradingPlanDocument document = JSON.readValue(facts.get().documentContent(), GradingPlanDocument.class);
            Map<String, PlanRunItem> original = originalOf(facts.get().runId());
            return document.items().stream().filter(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                    .map(GradingPlanDocument.Item::itemId).filter(id -> isScored(original.get(id))).toList();
        } catch (RuntimeException unreadable) {
            return List.of();
        }
    }

    private static boolean isScored(PlanRunItem item) {
        return item != null && GradingPlanItemResult.State.EVALUATED.name().equals(item.state());
    }

    private Map<String, PlanRunItem> originalOf(UUID runId) {
        Map<String, PlanRunItem> original = new HashMap<>();
        retests.findPlanRunItems(runId).forEach(item -> original.put(item.itemId(), item));
        return original;
    }

    private static Map<String, Entry> measurementsOf(String json) {
        return JSON.readValue(json, MEASUREMENTS);
    }

    private static List<RetestSeed> seedsOf(GradingPlanDocument document, Map<String, Entry> measured,
            Map<String, PlanRunItem> original) {
        List<RetestSeed> seeds = new ArrayList<>();
        for (GradingPlanDocument.Item item : document.items()) {
            Optional<RetestSeed> seed = item.source() == GradingPlan.Source.DETERMINISTIC
                    ? measuredSeed(item.itemId(), measured.get(item.itemId()))
                    : scoredSeed(item.itemId(), original.get(item.itemId()));
            if (seed.isEmpty()) {
                return List.of();
            }
            seeds.add(seed.get());
        }
        return seeds;
    }

    private static Optional<RetestSeed> measuredSeed(String itemId, Entry entry) {
        if (entry == null) {
            return Optional.empty();
        }
        return switch (entry.state()) {
            case PlanRetestEvidenceRecorder.EVALUATED -> Optional.of(new RetestSeed(itemId,
                    GradingPlanItemResult.State.EVALUATED, entry.score()));
            case PlanRetestEvidenceRecorder.NOT_APPLICABLE -> Optional.of(new RetestSeed(itemId,
                    GradingPlanItemResult.State.NOT_APPLICABLE, null));
            default -> Optional.empty();
        };
    }

    private static Optional<RetestSeed> scoredSeed(String itemId, PlanRunItem item) {
        if (isScored(item) && item.score() != null) {
            return Optional.of(new RetestSeed(itemId, GradingPlanItemResult.State.WAITING_TIER, null));
        }
        return item != null && GradingPlanItemResult.State.NOT_APPLICABLE.name().equals(item.state())
                ? Optional.of(new RetestSeed(itemId, GradingPlanItemResult.State.NOT_APPLICABLE, null))
                : Optional.empty();
    }

    private static Optional<GradingPlanItemResult> fromMeasurement(String itemId, Entry entry) {
        if (entry == null) {
            return Optional.empty();
        }
        return switch (entry.state()) {
            case PlanRetestEvidenceRecorder.EVALUATED -> Optional.of(new GradingPlanItemResult(itemId,
                    GradingPlanItemResult.State.EVALUATED, entry.score()));
            case PlanRetestEvidenceRecorder.NOT_APPLICABLE -> Optional.of(new GradingPlanItemResult(itemId,
                    GradingPlanItemResult.State.NOT_APPLICABLE, null));
            default -> Optional.empty();
        };
    }

    private static Optional<GradingPlanItemResult> fromOriginal(String itemId, PlanRunItem item) {
        if (item == null) {
            return Optional.empty();
        }
        if (isScored(item) && item.score() != null) {
            return Optional.of(new GradingPlanItemResult(itemId, GradingPlanItemResult.State.EVALUATED,
                    item.score()));
        }
        return GradingPlanItemResult.State.NOT_APPLICABLE.name().equals(item.state())
                ? Optional.of(new GradingPlanItemResult(itemId, GradingPlanItemResult.State.NOT_APPLICABLE, null))
                : Optional.empty();
    }
}
