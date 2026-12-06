package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentStarterTests.Starter;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.SuiteComponentMapping;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.DescriptorRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeYaml;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Finds the selected components that score only through their starter
 * hidden test as it was generated. The starter always passes, so such a
 * component earns its share for any code: every suite that scores it
 * selects nothing but the starter class or file, and the starter on the
 * tests branch is still the generated text (line endings aside). Editing
 * the starter, or any other suite scoring the component, clears it.
 */
@SuppressWarnings("PMD.CommentSize")
public final class StarterOnlyComponents {

    private StarterOnlyComponents() {
    }

    /**
     * The selected components only an unchanged starter scores.
     * @param document the composition
     * @param evaluation the private evaluation, null when there is none
     * @param gradingYaml the text of {@code tests/grading.yml}, null when absent
     * @param testsContent the text of a path of the tests branch, null when the
     *        file does not exist
     * @return their ids in component order; empty when any input is missing
     */
    public static Set<String> of(CompositionDocument document, EvaluationDocument evaluation, String gradingYaml,
            UnaryOperator<String> testsContent) {
        Set<String> found = new LinkedHashSet<>();
        List<String> selected = evaluation == null ? null : evaluation.selectedComponents();
        Optional<GradingDescriptor> descriptor = gradingYaml == null ? Optional.empty()
                : GradingDescriptor.read(gradingYaml).descriptor();
        if (document == null || document.components() == null || selected == null || descriptor.isEmpty()
                || testsContent == null) {
            return found;
        }
        Map<String, String> block = descriptor.get().hasMapping() ? descriptor.get().suiteToComponent()
                : SuiteComponentMapping.determined(descriptor.get(), selected).orElse(Map.of());
        Map<?, ?> suites = suitesById(gradingYaml);
        for (Component component : document.components()) {
            if (component != null && selected.contains(component.id())
                    && onlyStarter(component, descriptor.get().suiteIds(), block, suites, testsContent)) {
                found.add(component.id());
            }
        }
        return found;
    }

    private static boolean onlyStarter(Component component, List<String> suiteIds, Map<String, String> block,
            Map<?, ?> suites, UnaryOperator<String> testsContent) {
        Optional<Starter> starter = ComponentStarterTests.of(component);
        Optional<String> selector = starter.flatMap(StarterSuites::selector);
        if (selector.isEmpty()) {
            return false;
        }
        List<String> scoring = suiteIds.stream().filter(id -> component.id().equals(block.get(id))).toList();
        String stored = testsContent.apply(starter.get().file().path());
        return !scoring.isEmpty()
                && scoring.stream().allMatch(id -> List.of(selector.get()).equals(classesOf(suites.get(id))))
                && stored != null && stored.replace("\r\n", "\n").equals(starter.get().file().content());
    }

    // The suites of the descriptor by id; the descriptor already read, so a failure here only means no suite.
    private static Map<?, ?> suitesById(String gradingYaml) {
        Map<Object, Object> byId = new java.util.HashMap<>();
        try {
            if (SafeYaml.parse(gradingYaml) instanceof Map<?, ?> root && root.get("suites") instanceof List<?> list) {
                list.stream().filter(Map.class::isInstance).map(Map.class::cast)
                        .filter(suite -> suite.get("id") != null)
                        .forEach(suite -> byId.put(String.valueOf(suite.get("id")), suite));
            }
        } catch (DescriptorRejectedException unreadable) {
            return Map.of();
        }
        return byId;
    }

    private static List<String> classesOf(Object suite) {
        if (suite instanceof Map<?, ?> map && map.get("select") instanceof Map<?, ?> select
                && select.get("classes") instanceof List<?> classes) {
            return classes.stream().filter(Objects::nonNull).map(String::valueOf).toList();
        }
        return List.of();
    }
}
