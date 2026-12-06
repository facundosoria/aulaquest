package ar.edu.utn.frc.tup.p4.criteria.tool.pmd;

import java.util.Map;

/**
 * A rule of PMD chosen from the curated catalog, with the values of the properties it runs with.
 *
 * @param category PMD category of the rule, such as {@code design} or {@code codestyle}
 * @param name exact name of the rule in that category
 * @param properties property name and value, as the text PMD parses
 */
@SuppressWarnings("PMD.CommentSize")
public record PmdRule(String category, String name, Map<String, String> properties) {

    /**
     * A rule that runs with its default properties.
     * @param category PMD category
     * @param name rule name
     * @return the rule
     */
    public static PmdRule of(String category, String name) {
        return new PmdRule(category, name, Map.of());
    }

    /**
     * A rule with one property.
     * @param category PMD category
     * @param name rule name
     * @param property property name
     * @param value property value
     * @return the rule
     */
    public static PmdRule with(String category, String name, String property, String value) {
        return new PmdRule(category, name, Map.of(property, value));
    }
}
