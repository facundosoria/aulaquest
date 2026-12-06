package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews.CaseInput;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews.CaseResult;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews.ItemInput;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews.ItemOutcome;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews.Reason;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews.SimulatedState;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanSimulationInvalidException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Previews the grade a plan would produce for hypothetical per-criterion results. It reuses the view
 * rule of the challenge and the compatibility checks, the normalizer and the real {@link GradingPlanCalculator}, and it
 * writes nothing: no version, selection, pin, run, projection, approval, attempt or XP. It never
 * executes code and never calls a model; AI criteria take the caller-supplied score.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class GradingPlanSimulationService {
    /** Request path prefix of the cases list. */
    private static final String CASES = "cases[";
    /** Request path segment of a case's item list. */
    private static final String ITEMS = "].items";
    /** The same calculator the real run and publication use; it is stateless. */
    private static final GradingPlanCalculator CALCULATOR = new GradingPlanCalculator();
    /** Challenge lookup, read only. */
    private final PracticalChallengeJpaRepository challenges;
    /** Same document validation and defaults as the save path. */
    private final GradingPlanNormalizer normalizer;
    /** Course-cohort access rule: a simulation is a read, so view is enough. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Organization ownership for plan simulation; absent in slices without the authorization wiring. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks for plan simulation.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Simulates every case against the document, after the same checks as a save but without persisting.
     * @param challengeId owning challenge
     * @param caller authenticated teacher who may view the challenge
     * @param request unsaved document and hypothetical results
     * @return calculator outcome per case, in request order
     */
    @Transactional(readOnly = true)
    public GradingPlanSimulationViews.Response simulate(String challengeId, String caller,
                                                        GradingPlanSimulationViews.Request request) {
        var challenge = challenges.findByIdWithType(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        challengeAccess.requireView(challenge, caller);
        var document = normalizer.normalize(request.document(), GradingPlanAuthoringService.isRefactoring(challenge));
        GradingPlanAuthoringService.requireCompatible(challenge, document);
        var policy = document.policy();
        reject(fieldErrors(policy, request.cases()));
        String mandatoryCondition = BugFixGrading.isBugFixing(challenge) || RefactoringGrading.isRefactoring(challenge)
                ? GradingPlanSimulationViews.Response.UNVERIFIED : null;
        return new GradingPlanSimulationViews.Response(document.passingThreshold(),
                request.cases().stream().map(simulated -> simulate(policy, simulated)).toList(), mandatoryCondition);
    }

    private RuntimeException missingChallenge(String challengeId) {
        var missing = new PracticalChallengeNotFoundException(challengeId);
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }

    private static void reject(List<ErrorFieldApi> errors) {
        if (!errors.isEmpty()) {
            throw new GradingPlanSimulationInvalidException(errors);
        }
    }

    private static List<ErrorFieldApi> fieldErrors(GradingPlan policy, List<CaseInput> cases) {
        Map<String, GradingPlan.Item> planItems = new LinkedHashMap<>();
        policy.items().forEach(item -> planItems.put(item.itemId(), item));
        List<ErrorFieldApi> errors = new ArrayList<>();
        Set<String> caseIds = new HashSet<>();
        for (int index = 0; index < cases.size(); index++) {
            var current = cases.get(index);
            if (!caseIds.add(current.caseId())) {
                errors.add(error(CASES + index + "].case_id", PracticalErrorCode.VALIDATION_DUPLICATE, Map.of()));
            }
            caseErrors(index, current, planItems, errors);
        }
        return errors;
    }

    private static void caseErrors(int caseIndex, CaseInput current, Map<String, GradingPlan.Item> planItems,
                                   List<ErrorFieldApi> errors) {
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < current.items().size(); index++) {
            var input = current.items().get(index);
            String path = CASES + caseIndex + ITEMS + "[" + index + "]";
            var planItem = planItems.get(input.itemId());
            if (planItem == null) {
                errors.add(error(path + ".item_id", PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
            } else if (!seen.add(input.itemId())) {
                errors.add(error(path + ".item_id", PracticalErrorCode.VALIDATION_DUPLICATE, Map.of()));
            } else {
                scoreErrors(path + ".score", planItem, input, errors);
            }
        }
        for (String itemId : planItems.keySet()) {
            if (!seen.contains(itemId)) {
                errors.add(error(CASES + caseIndex + ITEMS, PracticalErrorCode.VALIDATION_REQUIRED,
                        Map.of("item_id", itemId)));
            }
        }
    }

    private static void scoreErrors(String path, GradingPlan.Item planItem, ItemInput input, List<ErrorFieldApi> errors) {
        BigDecimal score = input.score();
        if (input.state() == SimulatedState.NOT_APPLICABLE) {
            if (score != null) {
                errors.add(error(path, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
            }
        } else if (score == null) {
            errors.add(error(path, PracticalErrorCode.VALIDATION_REQUIRED, Map.of()));
        } else if (planItem.source() == GradingPlan.Source.NON_DETERMINISTIC && score.stripTrailingZeros().scale() > 0) {
            errors.add(error(path, PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()));
        }
    }

    private static ErrorFieldApi error(String field, PracticalErrorCode code, Map<String, Object> params) {
        return ErrorFieldApi.builder().field(field).code(code.code()).params(new LinkedHashMap<>(params)).build();
    }

    private static CaseResult simulate(GradingPlan policy, CaseInput current) {
        Map<String, ItemInput> inputs = new LinkedHashMap<>();
        current.items().forEach(input -> inputs.put(input.itemId(), input));
        var results = policy.items().stream().map(item -> {
            var input = inputs.get(item.itemId());
            return new GradingPlanItemResult(item.itemId(), input.state() == SimulatedState.EVALUATED
                    ? GradingPlanItemResult.State.EVALUATED : GradingPlanItemResult.State.NOT_APPLICABLE, input.score());
        }).toList();
        var calculated = CALCULATOR.calculate(policy, results);
        if (calculated.isEmpty()) {
            return new CaseResult(current.caseId(), current.label(), policy.items().stream()
                    .map(item -> ungraded(item, inputs.get(item.itemId()))).toList(), null, null, List.of(),
                    Reason.ALL_NOT_APPLICABLE);
        }
        var grade = calculated.get();
        return new CaseResult(current.caseId(), current.label(), grade.items().stream()
                .map(weighted -> outcome(weighted, grade, inputs.get(weighted.item().itemId()))).toList(),
                grade.automaticGrade(), grade.suggestedPass(), grade.failedMinimumItemIds(),
                reason(policy, grade));
    }

    private static Reason reason(GradingPlan policy, GradingPlanCalculator.CalculatedGrade grade) {
        if (grade.suggestedPass()) {
            return Reason.PASSED;
        }
        boolean below = grade.automaticGrade().compareTo(policy.passingThreshold()) < 0;
        boolean minimum = !grade.failedMinimumItemIds().isEmpty();
        if (below && minimum) {
            return Reason.BELOW_THRESHOLD_AND_MINIMUM_NOT_MET;
        }
        return below ? Reason.BELOW_THRESHOLD : Reason.MINIMUM_NOT_MET;
    }

    private static ItemOutcome outcome(GradingPlanCalculator.WeightedItem weighted,
                                       GradingPlanCalculator.CalculatedGrade grade, ItemInput input) {
        var item = weighted.item();
        Boolean minimumMet = !weighted.applicable() || item.minimum() == null ? null
                : !grade.failedMinimumItemIds().contains(item.itemId());
        return new ItemOutcome(item.itemId(), item.source(), input.state(), weighted.score(), item.weight(),
                weighted.effectiveWeight(), weighted.contribution(), weighted.exactContribution(), item.minimum(),
                minimumMet);
    }

    private static ItemOutcome ungraded(GradingPlan.Item item, ItemInput input) {
        return new ItemOutcome(item.itemId(), item.source(), input.state(), null, item.weight(), null, null, null,
                item.minimum(), null);
    }
}
