package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Cosmetic fixes the tolerant (v6) reader applies instead of rejecting an answer: it finds the object inside fences
 * or surrounding text, lowercases identifiers, coerces numeric scores and trims text and lists to their limits.
 *
 * <p>Nothing here repairs meaning: a missing criterion, an unreadable score or an empty feedback stays a failure for
 * the reader. Every fix that changes the model output is reported to a listener so it can be counted.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidLiteralsInIfCondition", "PMD.AssignmentInOperand",
        "PMD.PreserveStackTrace"})
public final class GradingOutputNormalizer {

    /** Longest criterion feedback kept. */
    public static final int MAX_FEEDBACK_LENGTH = 5000;
    /** Longest scoring guidance kept. */
    public static final int MAX_GUIDANCE_LENGTH = 1000;
    /** Longest single strength or improvement kept. */
    public static final int MAX_LIST_ITEM_LENGTH = 300;
    /** Longest private note for the teacher kept. */
    public static final int MAX_NOTES_LENGTH = 2000;
    /** Most strengths or improvements kept per criterion. */
    public static final int MAX_LIST_ITEMS = 2;
    /** Generic failure never carries provider output in its message. */
    private static final String INVALID_OUTPUT = "Model output does not match the pinned grading response contract";

    /** Rejects duplicate keys at every depth. */
    private static final JsonMapper STRICT = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();
    /** Accepts duplicate keys; used only to tell a duplicate key from text that is not JSON. */
    private static final JsonMapper LENIENT = JsonMapper.builder().build();

    /** Kinds of fix, so each can be counted. */
    public enum Normalization {
        /** The object was found inside fences or text before or after it. */
        WRAPPER_STRIPPED,
        /** A criterion identifier was lowercased or stripped. */
        CRITERION_ID_NORMALIZED,
        /** A numeric string or a decimal with no fraction became an integer score. */
        SCORE_COERCED,
        /** A text was longer than its limit and was cut. */
        TEXT_TRIMMED,
        /** A list had more items than allowed and the first ones were kept. */
        LIST_TRIMMED,
        /** An empty or non-text list item was dropped. */
        EMPTY_ITEM_DROPPED,
        /** A member the contract does not declare was ignored. */
        UNKNOWN_FIELD_IGNORED
    }

    private GradingOutputNormalizer() {
    }

    /**
     * First complete JSON object of a text, skipping fences and any text before or after it.
     * @param body complete untrusted model output
     * @return the object; duplicate keys inside it are a rejection, never a silent pick
     * @throws IllegalArgumentException when the text has no readable JSON object or repeats a key
     */
    public static JsonNode firstObject(String body) {
        if (body == null || body.isBlank()) {
            throw invalid();
        }
        int from = 0;
        while (true) {
            int start = body.indexOf('{', from);
            if (start < 0) {
                throw invalid();
            }
            int end = matchingBrace(body, start);
            if (end > 0) {
                String candidate = body.substring(start, end + 1);
                try {
                    return STRICT.readTree(candidate);
                } catch (JacksonException notStrict) {
                    if (readable(candidate)) {
                        // Valid JSON that fails only the strict reader repeats a key: ambiguous, so rejected.
                        throw invalid();
                    }
                }
            }
            from = start + 1;
        }
    }

    /**
     * Whether the text is just the object, with no fences or text around it.
     * @param body complete untrusted model output
     * @return false when the object had to be extracted
     */
    static boolean isBare(String body) {
        String stripped = body.strip();
        return stripped.startsWith("{") && stripped.endsWith("}");
    }

    private static boolean readable(String candidate) {
        try {
            LENIENT.readTree(candidate);
            return true;
        } catch (JacksonException notJson) {
            return false;
        }
    }

    private static int matchingBrace(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < text.length(); index++) {
            char current = text.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
            } else if (current == '"') {
                inString = true;
            } else if (current == '{') {
                depth++;
            } else if (current == '}' && --depth == 0) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Lowercased, stripped criterion identifier.
     * @param id identifier as the model wrote it
     * @param report listener of the fixes applied
     * @return the identifier to compare with the rubric
     */
    static String criterionId(String id, Consumer<Normalization> report) {
        String normalized = id.strip().toLowerCase(Locale.ROOT);
        if (!normalized.equals(id)) {
            report.accept(Normalization.CRITERION_ID_NORMALIZED);
        }
        return normalized;
    }

    /**
     * Reads a score as an integer.
     * @param value the {@code score} member
     * @param report listener of the fixes applied
     * @return the integer, or null when it is missing or cannot be read as a whole number
     */
    static Integer score(JsonNode value, Consumer<Normalization> report) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        if (value.isIntegralNumber()) {
            return value.canConvertToInt() ? value.intValue() : null;
        }
        BigDecimal decimal;
        if (value.isNumber()) {
            decimal = value.decimalValue();
        } else if (value.isTextual()) {
            try {
                decimal = new BigDecimal(value.asText().strip());
            } catch (NumberFormatException unreadable) {
                return null;
            }
        } else {
            return null;
        }
        if (decimal.stripTrailingZeros().scale() > 0) {
            return null;
        }
        try {
            int whole = decimal.intValueExact();
            report.accept(Normalization.SCORE_COERCED);
            return whole;
        } catch (ArithmeticException tooBig) {
            return null;
        }
    }

    /**
     * Text cut to a limit.
     * @param value the text
     * @param max longest length kept
     * @param report listener of the fixes applied
     * @return the stripped text, cut at {@code max} characters without splitting a surrogate pair
     */
    static String trim(String value, int max, Consumer<Normalization> report) {
        String stripped = value.strip();
        if (stripped.length() <= max) {
            return stripped;
        }
        report.accept(Normalization.TEXT_TRIMMED);
        int cut = max;
        if (Character.isHighSurrogate(stripped.charAt(cut - 1))) {
            cut--;
        }
        return stripped.substring(0, cut).stripTrailing();
    }

    /**
     * Optional text member: blank, missing or not text is absent.
     * @param value the member, possibly null
     * @param max longest length kept
     * @param report listener of the fixes applied
     * @return the trimmed text, or null
     */
    static String optionalText(JsonNode value, int max, Consumer<Normalization> report) {
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            return null;
        }
        return trim(value.asText(), max, report);
    }

    /**
     * Optional list of short sentences.
     * @param value the member, possibly null
     * @param report listener of the fixes applied
     * @return the first {@link #MAX_LIST_ITEMS} non-empty texts, each cut to {@link #MAX_LIST_ITEM_LENGTH}
     */
    static List<String> shortList(JsonNode value, Consumer<Normalization> report) {
        List<String> kept = new ArrayList<>();
        if (value == null || !value.isArray()) {
            return kept;
        }
        for (JsonNode item : value) {
            if (!item.isTextual() || item.asText().isBlank()) {
                report.accept(Normalization.EMPTY_ITEM_DROPPED);
                continue;
            }
            if (kept.size() >= MAX_LIST_ITEMS) {
                report.accept(Normalization.LIST_TRIMMED);
                break;
            }
            kept.add(trim(item.asText(), MAX_LIST_ITEM_LENGTH, report));
        }
        return kept;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(INVALID_OUTPUT);
    }
}
