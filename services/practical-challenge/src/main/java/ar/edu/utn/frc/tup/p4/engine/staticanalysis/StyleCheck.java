package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Closed catalog of the style criteria a professor can switch on or off
 * for a challenge. {@code NAME_NOT_DESCRIPTIVE} is not part of it: it is
 * informative, costs no points and is always reported.
 */
public enum StyleCheck {

    /**
     * Declarations that break the naming convention.
     */
    NAMING,

    /**
     * Methods longer than the line threshold.
     */
    LONG_METHOD,

    /**
     * String literals repeated across the solution.
     */
    DUPLICATE_LITERAL,

    /**
     * Local variables and imports that are never used.
     */
    UNUSED_CODE,

    /**
     * Empty catch blocks and catches of {@code Exception} or {@code Throwable}.
     */
    EMPTY_OR_BROAD_CATCH,

    /**
     * Console output ({@code System.out} / {@code System.err}) outside {@code main}.
     */
    SYSTEM_OUT_OUTSIDE_MAIN,

    /**
     * Classes with too many methods or too many lines.
     */
    LARGE_CLASS;

    /**
     * Separator of the stored form of a set of checks.
     */
    private static final String SEPARATOR = ",";

    /**
     * Every style criterion in the catalog, selectable by the professor.
     * @return a new mutable set with the whole catalog
     */
    public static Set<StyleCheck> all() {
        return EnumSet.allOf(StyleCheck.class);
    }

    /**
     * The criteria a rubric evaluates when it does not choose: the three
     * original ones. The rest are opt-in, so existing results do not change.
     * @return a new mutable set with the default criteria
     */
    public static Set<StyleCheck> defaults() {
        return EnumSet.of(NAMING, LONG_METHOD, DUPLICATE_LITERAL);
    }

    /**
     * Finds the criterion with the given id.
     * @param id the wire id, exactly as in the catalog
     * @return the criterion, or empty if the id is not in the catalog
     */
    public static Optional<StyleCheck> find(String id) {
        return Arrays.stream(values()).filter(check -> check.name().equals(id)).findFirst();
    }

    /**
     * Reads the stored form of a set of checks.
     * @param stored comma separated ids; blank means no criterion
     * @return the set of checks
     */
    public static Set<StyleCheck> fromStored(String stored) {
        Set<StyleCheck> checks = EnumSet.noneOf(StyleCheck.class);
        if (stored != null && !stored.isBlank()) {
            Arrays.stream(stored.split(SEPARATOR)).map(String::trim).map(StyleCheck::valueOf).forEach(checks::add);
        }
        return checks;
    }

    /**
     * Writes the stored form of a set of checks, in catalog order.
     * @param checks the set to store
     * @return comma separated ids, empty for no criterion
     */
    public static String toStored(Set<StyleCheck> checks) {
        return Arrays.stream(values()).filter(checks::contains).map(StyleCheck::name)
                .collect(Collectors.joining(SEPARATOR));
    }
}
