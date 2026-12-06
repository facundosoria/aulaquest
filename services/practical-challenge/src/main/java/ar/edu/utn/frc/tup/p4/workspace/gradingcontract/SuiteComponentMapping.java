package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Decides when the {@code suite_to_component} block of a challenge is fully determined by explicit data, so
 * Practical may write it instead of the teacher, and which components the declared suites score. The Sandbox
 * requires every suite to name exactly one selected component and every selected component to own a suite. With
 * exactly one selected component that leaves a single valid block, every suite on that component, so deriving it
 * resolves the only solution and guesses nothing. With two or more selected components many blocks are valid and
 * the teacher has to write one.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SuiteComponentMapping {

    private SuiteComponentMapping() {
    }

    /**
     * The only block the Sandbox accepts: the one the hidden test folders give when the caller computed it, and
     * otherwise the one the data determine when they leave exactly one.
     * @param input the content being checked
     * @return the folder-derived map when it exists; else every suite on the selected component when exactly one is
     *         selected and there is a suite; empty when the block is not determined: no evaluation, no suite, no
     *         selection or several selections
     */
    public static Optional<Map<String, String>> determined(GradingContractInput input) {
        if (input.derivedMapping() != null && !input.derivedMapping().isEmpty()) {
            return Optional.of(new LinkedHashMap<>(input.derivedMapping()));
        }
        return determined(input.descriptor(), input.selectedComponents());
    }

    /**
     * The same derivation over the data it reads.
     * @param descriptor the grading descriptor, with its suite ids
     * @param selectedComponents the components selected to be graded
     * @return every suite on the selected component when exactly one is selected and there is a suite; empty
     *         otherwise
     */
    public static Optional<Map<String, String>> determined(GradingDescriptor descriptor,
            List<String> selectedComponents) {
        List<String> suites = descriptor.suiteIds();
        if (selectedComponents.size() != 1 || suites.isEmpty()) {
            return Optional.empty();
        }
        Map<String, String> mapping = new LinkedHashMap<>();
        String component = selectedComponents.get(0);
        suites.forEach(suite -> mapping.put(suite, component));
        return Optional.of(mapping);
    }

    /**
     * The components at least one declared suite resolves to, through the block the teacher wrote or, when it is
     * absent, through the only block the data determine.
     * @param descriptor the grading descriptor
     * @param evaluation the private evaluation, null when the challenge has none
     * @return the ids some declared suite scores; empty when no suite scores anything
     */
    public static Set<String> gradedComponents(GradingDescriptor descriptor, EvaluationDocument evaluation) {
        List<String> selected = GradingContractInput.selectionOf(evaluation);
        Map<String, String> block = descriptor.hasMapping() ? descriptor.suiteToComponent()
                : determined(descriptor, selected).orElse(Map.of());
        return descriptor.suiteIds().stream().map(block::get).filter(component -> component != null)
                .collect(Collectors.toUnmodifiableSet());
    }
}
