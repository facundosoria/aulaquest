package ar.edu.utn.frc.tup.p4.criteria.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Typed parameter a criterion accepts, with the limits the back enforces.
 *
 * @param id snake_case key of the parameter in the rubric
 * @param type the type of the value
 * @param name short name shown to a person, in Spanish
 * @param help one sentence that explains the parameter
 * @param example an example value, as text
 * @param min lowest value, shortest text or fewest items; null means no lower bound
 * @param max highest value, longest text or most items; null means no upper bound
 * @param defaultValue value used when the rubric does not set the parameter
 * @param allowed the only values a TEXT parameter may take; empty means any
 */
@SuppressWarnings("PMD.CommentSize")
public record ParamSpec(String id, ParamType type, String name, String help, String example, BigDecimal min,
        BigDecimal max, Object defaultValue, List<String> allowed) {

    /** Longest value a choice parameter accepts. */
    private static final int CHOICE_MAX_LENGTH = 64;

    /**
     * Integer parameter.
     * @param id key of the parameter
     * @param name short name
     * @param help one sentence that explains it
     * @param min lowest value
     * @param max highest value
     * @param defaultValue default value
     * @return the parameter
     */
    public static ParamSpec integer(String id, String name, String help, int min, int max, int defaultValue) {
        return new ParamSpec(id, ParamType.INTEGER, name, help, String.valueOf(defaultValue),
                BigDecimal.valueOf(min), BigDecimal.valueOf(max), defaultValue, List.of());
    }

    /**
     * Boolean parameter.
     * @param id key of the parameter
     * @param name short name
     * @param help one sentence that explains it
     * @param defaultValue default value
     * @return the parameter
     */
    public static ParamSpec bool(String id, String name, String help, boolean defaultValue) {
        return new ParamSpec(id, ParamType.BOOLEAN, name, help, String.valueOf(defaultValue), null, null,
                defaultValue, List.of());
    }

    /**
     * Text parameter.
     * @param id key of the parameter
     * @param name short name
     * @param help one sentence that explains it
     * @param example example value
     * @param maxLength longest accepted text
     * @param defaultValue default value
     * @return the parameter
     */
    public static ParamSpec text(String id, String name, String help, String example, int maxLength,
            String defaultValue) {
        return new ParamSpec(id, ParamType.TEXT, name, help, example, BigDecimal.ZERO,
                BigDecimal.valueOf(maxLength), defaultValue, List.of());
    }

    /**
     * Text parameter limited to a list of values.
     * @param id key of the parameter
     * @param name short name
     * @param help one sentence that explains it
     * @param allowed the accepted values
     * @param defaultValue default value, one of them
     * @return the parameter
     */
    public static ParamSpec choice(String id, String name, String help, List<String> allowed, String defaultValue) {
        return new ParamSpec(id, ParamType.TEXT, name, help, defaultValue, BigDecimal.ONE,
                BigDecimal.valueOf(CHOICE_MAX_LENGTH), defaultValue, List.copyOf(allowed));
    }

    /**
     * List-of-texts parameter.
     * @param id key of the parameter
     * @param name short name
     * @param help one sentence that explains it
     * @param example example item
     * @param maxItems most items accepted
     * @param defaultValue default list
     * @return the parameter
     */
    public static ParamSpec list(String id, String name, String help, String example, int maxItems,
            List<String> defaultValue) {
        return new ParamSpec(id, ParamType.TEXT_LIST, name, help, example, BigDecimal.ZERO,
                BigDecimal.valueOf(maxItems), List.copyOf(defaultValue), List.of());
    }
}
