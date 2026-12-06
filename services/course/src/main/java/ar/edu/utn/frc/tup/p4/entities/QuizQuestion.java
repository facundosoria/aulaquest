package ar.edu.utn.frc.tup.p4.entities;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable single-choice question with its answer key (never sent to students).
 * @param id stable question identifier
 * @param text question statement
 * @param options ordered answer options
 * @param correctOptionId identifier of the single correct option
 */
public record QuizQuestion(UUID id, String text, List<QuizOption> options, UUID correctOptionId) {

    /** JSON key of the question identifier. */
    private static final String ID_KEY = "id";

    /** JSON key of the question text. */
    private static final String TEXT_KEY = "text";

    /** JSON key of the options list. */
    private static final String OPTIONS_KEY = "options";

    /** JSON key of the correct option identifier (answer key). */
    private static final String CORRECT_OPTION_KEY = "correctOptionId";

    /**
     * Creates the question keeping an unmodifiable copy of its options.
     * @param id stable question identifier
     * @param text question statement
     * @param options ordered answer options
     * @param correctOptionId identifier of the single correct option
     */
    public QuizQuestion {
        options = List.copyOf(options);
    }

    /**
     * Indicates whether the given option belongs to this question.
     *
     * @param optionId option identifier
     * @return true when the option is one of this question's options
     */
    public boolean hasOption(UUID optionId) {
        return options.stream().anyMatch(option -> option.id().equals(optionId));
    }

    /**
     * Indicates whether the given option is the correct answer.
     *
     * @param optionId chosen option identifier, possibly null
     * @return true when the chosen option is the answer key
     */
    public boolean isCorrect(UUID optionId) {
        return correctOptionId.equals(optionId);
    }

    /**
     * Returns the zero-based position of the correct option.
     *
     * @return index of the correct option within {@link #options()}
     */
    public int correctOptionIndex() {
        for (int index = 0; index < options.size(); index++) {
            if (options.get(index).id().equals(correctOptionId)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Serializes the question into the JSON-compatible settings structure.
     *
     * @return map representation of the question
     */
    public Map<String, Object> toSettings() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put(ID_KEY, id.toString());
        value.put(TEXT_KEY, text);
        value.put(OPTIONS_KEY, options.stream().map(QuizOption::toSettings).toList());
        value.put(CORRECT_OPTION_KEY, correctOptionId.toString());
        return value;
    }

    /**
     * Rebuilds a question from its JSON settings representation.
     *
     * @param raw map read from the settings document
     * @return the question
     */
    public static QuizQuestion fromSettings(Map<?, ?> raw) {
        List<QuizOption> options = new ArrayList<>();
        if (raw.get(OPTIONS_KEY) instanceof List<?> rawOptions) {
            for (Object rawOption : rawOptions) {
                if (rawOption instanceof Map<?, ?> optionMap) {
                    options.add(QuizOption.fromSettings(optionMap));
                }
            }
        }
        return new QuizQuestion(
                UUID.fromString(String.valueOf(raw.get(ID_KEY))),
                String.valueOf(raw.get(TEXT_KEY)),
                options,
                UUID.fromString(String.valueOf(raw.get(CORRECT_OPTION_KEY))));
    }
}
