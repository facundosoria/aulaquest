package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Decides whether a target plan version can recalculate the attempts that were graded with an original version.
 *
 * <p>Recalculation only reuses the item results the original run already accepted, so every target item must
 * have been evaluated the same way: the same item, source, reference and configuration, the same adapter policy
 * for deterministic items and the same LLM grading version for LLM items. The minimums and the passing threshold
 * must not change either, because the Motor's grade-rectified event carries only the quality. Weights and
 * priorities may change, and items may be removed, since the calculation redistributes the weights of what
 * remains. This class is pure: it reads the parsed documents and the projections, and never runs anything.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GradingRecalculationCompatibility {

    /** Message of an item that the original version never evaluated. */
    static final String NEW_ITEM_MESSAGE = "The item is not in the original plan version: it requires re-evaluation";

    /** Message of a changed minimum or passing threshold. */
    static final String MINIMUM_MESSAGE = "minimum or passing threshold changed: Motor's grade-rectified event "
            + "cannot carry a pass/fail change";

    /** Message of a changed item source, reference type or reference identity. */
    static final String REFERENCE_MESSAGE = "source or reference changed: the original result is not comparable";

    /** Message of a changed configuration. */
    static final String CONFIGURATION_MESSAGE = "configuration changed: the original result is not comparable";

    /** Message of a changed adapter policy of the deterministic items. */
    static final String ADAPTER_MESSAGE = "adapter policy version changed: the deterministic result is not comparable";

    /** Message of a changed LLM grading version. */
    static final String LLM_MESSAGE = "LLM grading version changed: the accepted LLM result is not comparable";

    /** Static checks only; the class is never instantiated. */
    private GradingRecalculationCompatibility() {
    }

    /**
     * Reads the grading inputs of one plan version.
     *
     * @param document the parsed plan document
     * @param adapterPolicyVersion the adapter policy version stored with the version
     * @param llmGradingVersions the LLM grading version of each LLM item, by item id
     */
    public record Snapshot(GradingPlanDocument document, String adapterPolicyVersion,
            Map<String, UUID> llmGradingVersions) {
    }

    /**
     * One reason why the target version cannot recalculate the original one.
     *
     * @param itemId the item concerned, or null for a document-level problem
     * @param code the stable kind of the problem
     * @param message the human-readable explanation
     */
    public record Problem(String itemId, Code code, String message) {
    }

    /** Stable kinds of problems, for clients that branch on them. */
    public enum Code {
        /** The item does not exist in the original version. */
        NEW_ITEM,
        /** The item source, reference type or reference identity changed. */
        REFERENCE_CHANGED,
        /** The normalized configuration changed. */
        CONFIGURATION_CHANGED,
        /** The adapter policy version changed for a deterministic item. */
        ADAPTER_POLICY_CHANGED,
        /** The LLM grading version changed for an LLM item. */
        LLM_VERSION_CHANGED,
        /** A per-item minimum or the passing threshold changed. */
        MINIMUM_OR_THRESHOLD_CHANGED
    }

    /**
     * Lists every reason why the target cannot recalculate attempts graded with the original version.
     *
     * @param original the version the attempts were graded with
     * @param target the version to recalculate with
     * @return the problems, empty when the target is compatible
     */
    public static List<Problem> check(Snapshot original, Snapshot target) {
        Map<String, GradingPlanDocument.Item> originalItems = original.document().items().stream()
                .collect(Collectors.toMap(GradingPlanDocument.Item::itemId, Function.identity()));
        List<Problem> problems = new ArrayList<>();
        if (!sameDecimal(original.document().passingThreshold(), target.document().passingThreshold())) {
            problems.add(new Problem(null, Code.MINIMUM_OR_THRESHOLD_CHANGED, MINIMUM_MESSAGE));
        }
        for (GradingPlanDocument.Item item : target.document().items()) {
            GradingPlanDocument.Item previous = originalItems.get(item.itemId());
            if (previous == null) {
                problems.add(new Problem(item.itemId(), Code.NEW_ITEM, NEW_ITEM_MESSAGE));
                continue;
            }
            problems.addAll(compareItem(original, target, previous, item));
        }
        return List.copyOf(problems);
    }

    private static List<Problem> compareItem(Snapshot original, Snapshot target, GradingPlanDocument.Item previous,
            GradingPlanDocument.Item item) {
        List<Problem> problems = new ArrayList<>();
        String id = item.itemId();
        if (previous.source() != item.source() || previous.refType() != item.refType()
                || !Objects.equals(previous.refId(), item.refId())) {
            problems.add(new Problem(id, Code.REFERENCE_CHANGED, REFERENCE_MESSAGE));
        }
        if (!Objects.equals(previous.configuration(), item.configuration())) {
            problems.add(new Problem(id, Code.CONFIGURATION_CHANGED, CONFIGURATION_MESSAGE));
        }
        if (item.source() == GradingPlan.Source.DETERMINISTIC
                && !Objects.equals(original.adapterPolicyVersion(), target.adapterPolicyVersion())) {
            problems.add(new Problem(id, Code.ADAPTER_POLICY_CHANGED, ADAPTER_MESSAGE));
        }
        if (item.source() == GradingPlan.Source.NON_DETERMINISTIC && !Objects.equals(
                original.llmGradingVersions().get(id), target.llmGradingVersions().get(id))) {
            problems.add(new Problem(id, Code.LLM_VERSION_CHANGED, LLM_MESSAGE));
        }
        if (!sameDecimal(previous.minimum(), item.minimum())) {
            problems.add(new Problem(id, Code.MINIMUM_OR_THRESHOLD_CHANGED, MINIMUM_MESSAGE));
        }
        return problems;
    }

    private static boolean sameDecimal(BigDecimal first, BigDecimal second) {
        if (first == null || second == null) {
            return Objects.isNull(first) && Objects.isNull(second);
        }
        return first.compareTo(second) == 0;
    }
}
