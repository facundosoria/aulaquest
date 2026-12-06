package ar.edu.utn.frc.tup.p4.criteria.catalog;

import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The closed registry of criteria. A rubric can only choose among these, with validated
 * parameters; nobody uploads rules. It is declared as a bean by the criteria configuration.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CriteriaCatalog {

    /** Checks by id, in catalog order. */
    private final Map<String, CriterionCheck> checks = new LinkedHashMap<>();

    /**
     * Builds the registry.
     * @param available every check of the application
     * @throws IllegalStateException if two checks share an id
     */
    public CriteriaCatalog(List<CriterionCheck> available) {
        available.stream()
                .sorted(Comparator.comparing((CriterionCheck check) -> check.descriptor().category())
                        .thenComparing(check -> check.descriptor().id()))
                .forEach(check -> {
                    if (checks.putIfAbsent(check.descriptor().id(), check) != null) {
                        throw new IllegalStateException("Duplicated criterion id " + check.descriptor().id());
                    }
                });
    }

    /**
     * Finds a check.
     * @param id the id of the criterion
     * @return the check, or empty if the catalog has none with that id
     */
    public Optional<CriterionCheck> find(String id) {
        return Optional.ofNullable(checks.get(id));
    }

    /**
     * Every criterion, grouped by category and sorted by id.
     * @return the descriptors
     */
    public List<CriterionDescriptor> descriptors() {
        return checks.values().stream().map(CriterionCheck::descriptor).toList();
    }

    /**
     * The ids of every criterion.
     * @return the ids, in catalog order
     */
    public List<String> ids() {
        return List.copyOf(checks.keySet());
    }

    /**
     * Criteria that can be evaluated, fully or partially, for a language.
     * @param language the language
     * @return the descriptors that are not NOT_APPLICABLE for it
     */
    public List<CriterionDescriptor> descriptorsFor(ProgrammingLanguage language) {
        return descriptors().stream()
                .filter(descriptor -> descriptor.supportFor(language).applicability() != Applicability.NOT_APPLICABLE)
                .toList();
    }
}
