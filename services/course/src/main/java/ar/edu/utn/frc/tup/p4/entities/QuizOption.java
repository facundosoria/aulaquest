package ar.edu.utn.frc.tup.p4.entities;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable answer option of a quiz question. It never knows whether it is
 * the correct one: the key lives in {@link QuizQuestion#correctOptionId()}.
 *
 * @param id stable option identifier
 * @param text option text shown to the student
 */
public record QuizOption(UUID id, String text) {

    /** JSON key of the option identifier. */
    private static final String ID_KEY = "id";

    /** JSON key of the option text. */
    private static final String TEXT_KEY = "text";

    /**
     * Serializes the option into the JSON-compatible settings structure.
     *
     * @return map representation of the option
     */
    public Map<String, Object> toSettings() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put(ID_KEY, id.toString());
        value.put(TEXT_KEY, text);
        return value;
    }

    /**
     * Rebuilds an option from its JSON settings representation.
     *
     * @param raw map read from the settings document
     * @return the option
     */
    public static QuizOption fromSettings(Map<?, ?> raw) {
        return new QuizOption(UUID.fromString(String.valueOf(raw.get(ID_KEY))),
                String.valueOf(raw.get(TEXT_KEY)));
    }
}
