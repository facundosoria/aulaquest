package ar.edu.utn.frc.tup.p4.engine.rubric;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Immutable rubric content for the practical LLM evaluator, not an HTTP DTO.
 * Public criteria and private instructions remain separate; this object must not be exposed directly to students.
 * @param criteria ordered, freely named grading criteria with weights totaling exactly 100
 * @param instructionSections ordered private teacher instructions; empty when no additional guidance is needed
 * @param platformInstructions rules written by the teacher in place of the platform's editable rules; null keeps
 *                             the platform's. The sandbox, score and answer-format rules and the instructions each
 *                             template adds for its output format always follow and are never replaced
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record GradingRubric(List<Criterion> criteria, List<InstructionSection> instructionSections,
        @JsonInclude(JsonInclude.Include.NON_NULL) String platformInstructions) {
    /** Longest custom base instructions accepted, so a prompt cannot grow without bound. */
    public static final int MAX_PLATFORM_INSTRUCTIONS = 8000;

    /** Total percentage assigned across the rubric. */
    private static final BigDecimal TOTAL_WEIGHT = BigDecimal.valueOf(100);

    /** Stable identifiers suitable for future snake_case wire projections. */
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");

    /**
     * Creates a rubric that keeps the platform's base instructions.
     * @param graded freely named criteria
     * @param guidance private teacher guidance
     */
    public GradingRubric(List<Criterion> graded, List<InstructionSection> guidance) {
        this(graded, guidance, null);
    }

    /**
     * Copies and validates the entire content before it can become a grading version.
     * @param criteria freely named criteria
     * @param instructionSections private teacher guidance
     */
    public GradingRubric {
        if (criteria == null || criteria.isEmpty()) {
            throw new IllegalArgumentException("At least one grading criterion is required");
        }
        criteria = uniqueCopy(criteria, Criterion::id, "criteria");
        instructionSections = uniqueCopy(instructionSections, InstructionSection::id, "instruction_sections");
        if (platformInstructions != null
                && (platformInstructions.isBlank() || platformInstructions.length() > MAX_PLATFORM_INSTRUCTIONS)) {
            throw new IllegalArgumentException(
                    "Custom instructions must be non-blank and at most " + MAX_PLATFORM_INSTRUCTIONS + " characters");
        }
        BigDecimal total = criteria.stream().map(Criterion::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(TOTAL_WEIGHT) != 0) {
            throw new IllegalArgumentException("Grading criterion weights must total exactly 100");
        }
    }

    /**
     * Public grading expectations, independent of the internal engine's fixed dimensions.
     * @param id stable snake_case identifier
     * @param label human-readable name
     * @param description observable expectations for this criterion
     * @param weight positive percentage, at most 100
     */
    public record Criterion(String id, String label, String description, BigDecimal weight) {

        /**
         * Validates one criterion without rounding its weight or rewriting teacher text.
         * @param id stable identifier
         * @param label criterion name
         * @param description grading expectations
         * @param weight percentage of the final grade
         */
        public Criterion {
            requireIdentifier(id);
            requireText(label, "Criterion label");
            requireText(description, "Criterion description");
            if (weight == null || weight.signum() <= 0 || weight.compareTo(TOTAL_WEIGHT) > 0) {
                throw new IllegalArgumentException("Each criterion weight must be greater than 0 and at most 100");
            }
        }
    }

    /**
     * Private teacher guidance, never part of the student-facing rubric projection.
     * @param id stable snake_case section identifier
     * @param title section heading
     * @param content instructions preserved verbatim
     */
    public record InstructionSection(String id, String title, String content) {

        /**
         * Validates a section without changing its content or whitespace.
         * @param id section identifier
         * @param title heading
         * @param content private instructions
         */
        public InstructionSection {
            requireIdentifier(id);
            requireText(title, "Instruction title");
            requireText(content, "Instruction content");
        }
    }

    private static <T> List<T> uniqueCopy(List<T> values, Function<T, String> identifier, String field) {
        if (values == null) {
            throw new IllegalArgumentException(field + " must be provided");
        }
        Set<String> ids = new HashSet<>();
        for (T value : values) {
            if (value == null || !ids.add(identifier.apply(value))) {
                throw new IllegalArgumentException(field + " must contain non-null entries with unique identifiers");
            }
        }
        return List.copyOf(values);
    }

    private static void requireIdentifier(String value) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Identifiers must use lowercase snake_case");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
