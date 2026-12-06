package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * Turns schema violations of a rejected answer into a corrective instruction.
 *
 * <p>Nothing free-form from the peer or the model reaches the prompt: only
 * pointers made of known segments and messages with the shapes emitted by the
 * peer's output validator are kept; anything else becomes a generic text.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition", "PMD.InsufficientStringBufferDeclaration"})
public final class GradingSchemaRepair {

    /** Most violations kept in the instruction. */
    private static final int MAX_ERRORS = 10;
    /** Separator between the pointer and the message of one stored line. */
    private static final String SEPARATOR = ": ";
    /** Pointer shown when the reported one is not made of known segments. */
    private static final String ROOT = "response";
    /** Message shown when the reported one has no known shape. */
    private static final String GENERIC = "does not satisfy the response schema";
    /** Initial capacity of the rendered instruction. */
    private static final int INSTRUCTION_CAPACITY = 512;
    /** Start of every pointer. */
    private static final String POINTER_START = "/";
    /** Longest array index accepted in a pointer. */
    private static final int MAX_INDEX_DIGITS = 4;
    /** Property names of the grading and review response schemas. */
    private static final Set<String> PROPERTIES = Set.of("criteria", "criterion_id", "score", "feedback",
            "scoring_guidance", "strengths", "improvements", "notes_for_teacher", "summary", "comments", "path",
            "start_line", "end_line", "body", "verdict",
            "violation", "evidence", "excerpt", "reason");
    /** Messages of the peer validator that carry no value. */
    private static final Set<String> FIXED_MESSAGES = Set.of("does not match pattern",
            "pattern evaluation exceeded its limit", "value not in enum", "is required", "is not allowed",
            "output is not valid JSON");
    /** Bound violated, with its numeric limit. */
    private static final Pattern BOUND = Pattern.compile(
            "violates (minLength|maxLength|minItems|maxItems|minimum|maximum) (-?\\d{1,12}(?:\\.\\d{1,12})?)");
    /** Type mismatch. */
    private static final Pattern TYPE = Pattern.compile("expected (object|array|string|integer|number|boolean|null)");
    /** Message of a length violation, as stored. */
    private static final Pattern MIN_LENGTH = Pattern.compile("violates minLength (\\d{1,12})");
    /** Prefix of a stored line that names a feedback review violation instead of a schema one. */
    private static final String REVIEW_PREFIX = "review" + SEPARATOR;
    /** Violation kept for any rejection whose named violation is not one of the known ones. */
    private static final String REJECTED = "REJECTED";
    /** Fixed correction request of every violation; nothing from the review answer reaches the prompt. */
    private static final Map<String, String> REVIEW_INSTRUCTIONS = Map.of(
            "SOLUTION", "Your previous feedback was rejected because it gave the solution (code, a patch or exact "
                    + "steps). Rewrite every text without code or step-by-step fixes; explain the problem and the "
                    + "concept to review instead.",
            "PRIVATE_GUIDANCE", "Your previous feedback was rejected because it revealed the private teacher "
                    + "guidance. Rewrite it without quoting, paraphrasing or summarising that guidance.",
            "INVENTED_REFERENCE", "Your previous feedback was rejected because it mentioned a test, measurement, "
                    + "file or line that is not in the input. Mention only supplied files, lines and facts.",
            "CONTRADICTED_CLAIM", "Your previous feedback was rejected because a claim about the submission "
                    + "contradicts the submitted files or the execution facts. Check every claim against the input.",
            "UNSAFE_TEXT", "Your previous feedback was rejected by an automatic safety check. Rewrite it as plain "
                    + "explanatory sentences without code.",
            REJECTED, "Your previous feedback was rejected. Rewrite it following every rule above.");
    /** Closing line of every correction request of rejected feedback. */
    private static final String REVIEW_CLOSING = "Keep each score unless your corrected reasoning changes it.";

    private GradingSchemaRepair() {
    }

    /**
     * Keeps the bounded, sanitized violations of a peer receipt.
     * @param errors the {@code schema_errors} array, possibly missing
     * @return one {@code pointer: message} entry per violation, or empty
     */
    public static List<String> sanitize(JsonNode errors) {
        List<String> lines = new ArrayList<>();
        if (errors == null || !errors.isArray()) {
            return lines;
        }
        for (JsonNode error : errors) {
            if (lines.size() >= MAX_ERRORS) {
                break;
            }
            lines.add(pointer(text(error.path("path"))) + SEPARATOR + message(text(error.path("message"))));
        }
        return lines;
    }

    private static String text(JsonNode node) {
        return node.isTextual() ? node.asText() : "";
    }

    private static String pointer(String path) {
        if (path.isEmpty() || !path.startsWith(POINTER_START)) {
            return ROOT;
        }
        for (String segment : path.substring(1).split(POINTER_START, -1)) {
            boolean index = !segment.isEmpty() && segment.length() <= MAX_INDEX_DIGITS
                    && segment.chars().allMatch(Character::isDigit);
            if (!index && !PROPERTIES.contains(segment)) {
                return ROOT;
            }
        }
        return path;
    }

    private static String message(String message) {
        if (FIXED_MESSAGES.contains(message) || BOUND.matcher(message).matches() || TYPE.matcher(message).matches()) {
            return message;
        }
        return GENERIC;
    }

    /**
     * Joins sanitized violations into the text retained on the ledger row.
     * @param lines sanitized violations
     * @return the retained note, or null when there is none
     */
    public static String note(List<String> lines) {
        return lines == null || lines.isEmpty() ? null : String.join("\n", lines);
    }

    /**
     * Stored line for rejected feedback. Only the closed set of violations of the review reaches the note; anything
     * else, including text the model or the peer produced, is stored as a plain rejection.
     * @param violation violation named by the review or the deterministic guard, possibly null
     * @return {@code review: X} for a known violation, otherwise {@code review: REJECTED}
     */
    public static String reviewNote(String violation) {
        return REVIEW_PREFIX + (violation != null && REVIEW_INSTRUCTIONS.containsKey(violation)
                ? violation : REJECTED);
    }

    /**
     * Violation held by a stored note of rejected feedback.
     * @param note retained note, possibly null
     * @return the known violation, or {@code REJECTED} when the note holds none
     */
    public static String violationOf(String note) {
        if (note != null) {
            for (String line : note.split("\n")) {
                if (line.startsWith(REVIEW_PREFIX)) {
                    String violation = line.substring(REVIEW_PREFIX.length());
                    return REVIEW_INSTRUCTIONS.containsKey(violation) ? violation : REJECTED;
                }
            }
        }
        return REJECTED;
    }

    /**
     * Renders the corrective instruction appended to a repair prompt.
     * @param note retained violations, one per line
     * @return the instruction text, starting with a blank line
     */
    public static String instruction(String note) {
        List<String> schemaLines = new ArrayList<>();
        boolean review = false;
        for (String line : note.split("\n")) {
            if (line.startsWith(REVIEW_PREFIX)) {
                review = true;
            } else {
                schemaLines.add(line);
            }
        }
        StringBuilder text = new StringBuilder();
        if (!schemaLines.isEmpty()) {
            text.append(schemaInstruction(schemaLines));
        }
        if (review) {
            text.append(text.isEmpty() ? "\n\n" : "\n").append(REVIEW_INSTRUCTIONS.get(violationOf(note)))
                    .append('\n').append(REVIEW_CLOSING).append('\n');
        }
        return text.toString();
    }

    private static String schemaInstruction(List<String> lines) {
        StringBuilder text = new StringBuilder(INSTRUCTION_CAPACITY).append(
                "\n\nYour previous answer was rejected because it did not satisfy the response schema:\n");
        for (String line : lines) {
            int cut = line.indexOf(SEPARATOR);
            String path = cut < 0 ? ROOT : line.substring(0, cut);
            String message = cut < 0 ? GENERIC : line.substring(cut + SEPARATOR.length());
            Matcher length = MIN_LENGTH.matcher(message);
            text.append("- `").append(path).append("` ")
                    .append(length.matches() ? "must be at least " + length.group(1) + " characters long" : message)
                    .append('\n');
        }
        text.append("Answer again with the complete JSON object. Write every criterion feedback and the summary as "
                + "complete sentences, at least two sentences each and well above the minimum length.\n");
        return text.toString();
    }
}
