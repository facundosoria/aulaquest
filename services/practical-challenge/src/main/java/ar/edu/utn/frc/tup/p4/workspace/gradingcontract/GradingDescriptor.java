package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.DescriptorRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing.SafeYaml;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The part of {@code tests/grading.yml} the grading contract looks at: the profile, the suite ids and the
 * {@code suite_to_component} block. It is read with the safe YAML parser of the template validation; every other
 * key is the Sandbox's business and is left alone.
 *
 * @param profile the declared profile, null when absent
 * @param suiteIds the suite ids in file order
 * @param suiteToComponent the suite to component block, null when the key is absent
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingDescriptor(String profile, List<String> suiteIds, Map<String, String> suiteToComponent) {

    /** Path of the descriptor on the tests branch. */
    public static final String PATH = "tests/grading.yml";

    /** Root key of the suite to component block. */
    public static final String SUITE_TO_COMPONENT = "suite_to_component";

    /**
     * Copies the collections so the descriptor stays immutable; the order of the block is kept.
     * @param profile the declared profile, null when absent
     * @param suiteIds the suite ids in file order
     * @param suiteToComponent the suite to component block, null when the key is absent
     */
    @SuppressWarnings({"PMD.UnusedAssignment", "PMD.NullAssignment"})
    public GradingDescriptor {
        suiteIds = List.copyOf(suiteIds);
        suiteToComponent = suiteToComponent == null ? null
                : Collections.unmodifiableMap(new LinkedHashMap<>(suiteToComponent));
    }

    /**
     * Tells whether the descriptor carries the block.
     * @return true when {@code suite_to_component} is present
     */
    public boolean hasMapping() {
        return suiteToComponent != null;
    }

    /**
     * The same descriptor with another block.
     * @param mapping the block, null to drop it
     * @return the descriptor
     */
    public GradingDescriptor withMapping(Map<String, String> mapping) {
        return new GradingDescriptor(profile, suiteIds, mapping);
    }

    /**
     * Reads a descriptor.
     * @param yaml the text of {@code tests/grading.yml}
     * @return the descriptor, or the reasons it cannot be read
     */
    public static Readout read(String yaml) {
        Object loaded;
        try {
            loaded = SafeYaml.parse(yaml);
        } catch (DescriptorRejectedException rejected) {
            return Readout.refused("no es un YAML válido (" + rejected.getMessage() + ")");
        }
        if (!(loaded instanceof Map<?, ?> root)) {
            return Readout.refused("tiene que ser un mapa YAML con las claves profile y suites");
        }
        List<String> problems = new ArrayList<>();
        String profile = root.get("profile") instanceof String text && !text.isBlank() ? text.trim() : null;
        List<String> suites = suiteIds(root.get("suites"), problems);
        Map<String, String> mapping = root.containsKey(SUITE_TO_COMPONENT)
                ? mapping(root.get(SUITE_TO_COMPONENT), problems) : null;
        return problems.isEmpty() ? new Readout(Optional.of(new GradingDescriptor(profile, suites, mapping)), List.of())
                : new Readout(Optional.empty(), problems);
    }

    private static List<String> suiteIds(Object raw, List<String> problems) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            problems.add("suites tiene que ser una lista");
            return List.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        for (Object item : items) {
            Object id = item instanceof Map<?, ?> suite ? suite.get("id") : null;
            if (!(id instanceof String text) || text.isBlank()) {
                problems.add("cada suite necesita un id de texto");
            } else if (!ids.add(text.trim())) {
                problems.add("el id de suite '" + text.trim() + "' está repetido");
            }
        }
        return List.copyOf(ids);
    }

    private static Map<String, String> mapping(Object raw, List<String> problems) {
        if (!(raw instanceof Map<?, ?> block)) {
            problems.add(SUITE_TO_COMPONENT + " tiene que ser un mapa de suite a componente");
            return Map.of();
        }
        Map<String, String> mapping = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : block.entrySet()) {
            if (!(entry.getKey() instanceof String suite) || !(entry.getValue() instanceof String component)) {
                problems.add(SUITE_TO_COMPONENT + " sólo admite pares de texto suite: componente");
            } else {
                mapping.put(suite.trim(), component.trim());
            }
        }
        return mapping;
    }

    /**
     * The result of reading a descriptor.
     * @param descriptor the descriptor, empty when it could not be read
     * @param problems why it could not be read, in Spanish
     */
    public record Readout(Optional<GradingDescriptor> descriptor, List<String> problems) {

        /**
         * Copies the problems.
         * @param descriptor the descriptor, empty when it could not be read
         * @param problems why it could not be read
         */
        public Readout {
            problems = List.copyOf(problems);
        }

        private static Readout refused(String problem) {
            return new Readout(Optional.empty(), List.of(problem));
        }
    }
}
