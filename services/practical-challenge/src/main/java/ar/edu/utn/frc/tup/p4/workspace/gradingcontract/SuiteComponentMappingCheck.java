package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The composition half of the contract, as the Sandbox enforces it ({@code GradingYamlParser},
 * {@code CompositionPlanReader}, {@code CompositionPlan}): the evaluation and {@code suite_to_component} come
 * together or not at all, the block names every suite of {@code grading.yml} and nothing else, and each suite points
 * to a declared and selected component.
 *
 * <p>A selected component does not need a suite of its own, and a descriptor without suites is not a problem: the
 * product decision, which Sandbox accepts since its #749, is that a component no suite scores is published with the
 * {@code COMPONENT_NOT_SCORED} warning of the composition instead of being refused. Every other rule stays: a block
 * that names a suite the descriptor does not declare, that leaves a declared suite unmapped, or that points to an
 * undeclared or unselected component is still a problem.
 *
 * <p>An evaluation without a selection is left to the publication blockers of the composition module, which
 * already refuse it.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class SuiteComponentMappingCheck implements GradingContractCheck {

    @Override
    public List<GradingContractProblem> check(GradingContractInput input) {
        GradingDescriptor descriptor = input.descriptor();
        if (input.evaluation() == null) {
            return descriptor.hasMapping() ? List.of(problem(GradingContractProblem.MAPPING_WITHOUT_EVALUATION,
                    GradingDescriptor.SUITE_TO_COMPONENT + " sólo se usa con una composición evaluada: falta "
                            + "tests/composition-evaluation.json. Quitá el bloque o configurá la evaluación"))
                    : List.of();
        }
        List<String> selected = input.selectedComponents();
        if (selected.isEmpty()) {
            return List.of();
        }
        if (!descriptor.hasMapping()) {
            return descriptor.suiteIds().isEmpty() ? List.of() : List.of(missing(input, selected));
        }
        return mappingProblems(input, selected);
    }

    private static GradingContractProblem missing(GradingContractInput input, List<String> selected) {
        Optional<Map<String, String>> determined = SuiteComponentMapping.determined(input);
        if (determined.isPresent()) {
            return problem(GradingContractProblem.MAPPING_MISSING, "falta " + GradingDescriptor.SUITE_TO_COMPONENT
                    + ". Guardá el desafío en el editor para que Practical lo genere, o agregalo: "
                    + SuiteToComponentBlock.inline(determined.get()));
        }
        return problem(GradingContractProblem.MAPPING_MISSING, "falta " + GradingDescriptor.SUITE_TO_COMPONENT
                + ". Hay " + selected.size() + " componentes seleccionados (" + String.join(", ", selected)
                + ") y Practical no puede decidir solo a cuál pertenece cada suite: asigná cada suite ("
                + String.join(", ", input.descriptor().suiteIds()) + ") a uno de ellos con el formato "
                + GradingDescriptor.SUITE_TO_COMPONENT + ": {<suite>: <componente>}");
    }

    private static List<GradingContractProblem> mappingProblems(GradingContractInput input, List<String> selected) {
        GradingDescriptor descriptor = input.descriptor();
        Map<String, String> mapping = descriptor.suiteToComponent();
        Optional<Set<String>> declared = input.declaredComponents();
        List<GradingContractProblem> problems = new ArrayList<>();
        for (Map.Entry<String, String> entry : mapping.entrySet()) {
            String suite = entry.getKey();
            String component = entry.getValue();
            if (!descriptor.suiteIds().contains(suite)) {
                problems.add(problem(GradingContractProblem.MAPPING_UNKNOWN_SUITE, GradingDescriptor.SUITE_TO_COMPONENT
                        + " nombra la suite '" + suite + "', que no está en suites"));
            } else if (declared.isPresent() && !declared.get().contains(component)) {
                problems.add(problem(GradingContractProblem.COMPONENT_UNKNOWN, "la suite '" + suite
                        + "' apunta al componente '" + component + "', que la composición no declara. Componentes "
                        + "seleccionados: " + String.join(", ", selected)));
            } else if (!selected.contains(component)) {
                problems.add(problem(GradingContractProblem.COMPONENT_NOT_SELECTED, "la suite '" + suite
                        + "' apunta al componente '" + component + "', que no está seleccionado para corregir. "
                        + "Componentes seleccionados: " + String.join(", ", selected)));
            }
        }
        List<String> unmapped = descriptor.suiteIds().stream().filter(suite -> !mapping.containsKey(suite)).toList();
        if (!unmapped.isEmpty()) {
            problems.add(problem(GradingContractProblem.MAPPING_INCOMPLETE, "a " + GradingDescriptor.SUITE_TO_COMPONENT
                    + " le faltan las suites " + String.join(", ", unmapped) + "; cada suite tiene que apuntar a "
                    + "uno de los componentes seleccionados (" + String.join(", ", selected) + ")"));
        }
        return problems;
    }

    private static GradingContractProblem problem(String code, String message) {
        return new GradingContractProblem(code, message);
    }
}
