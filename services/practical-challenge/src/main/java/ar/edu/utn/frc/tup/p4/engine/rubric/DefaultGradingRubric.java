package ar.edu.utn.frc.tup.p4.engine.rubric;

import java.math.BigDecimal;
import java.util.List;

/** Starting content for teacher customization, separate from the internal engine's evaluation profiles. */
@SuppressWarnings("PMD.CommentSize")
public final class DefaultGradingRubric {

    /**
     * Platform prompt identity to pin alongside the initial rubric content: score bands, evidence-first procedure
     * and structured feedback.
     */
    public static final String PROMPT_TEMPLATE_VERSION = "practical-grading-v6";

    /** Historical identity still supported for versions that were saved and approved under it. */
    public static final String LEGACY_PROMPT_TEMPLATE_VERSION = "practical-grading-v1";

    /** Initial percentage assigned to functional behavior. */
    private static final BigDecimal CORRECTNESS_WEIGHT = BigDecimal.valueOf(70);

    /** Initial percentage assigned to readability and maintainability. */
    private static final BigDecimal QUALITY_WEIGHT = BigDecimal.valueOf(30);

    private DefaultGradingRubric() {
    }

    /**
     * Returns valid starting content without allocating a challenge version or invoking any model.
     * @return immutable content that teachers can copy, replace or extend
     */
    public static GradingRubric create() {
        return new GradingRubric(List.of(
                new GradingRubric.Criterion("functional_correctness", "Functional correctness",
                        "Evaluate the submitted implementation against the requirements and sandbox evidence.", CORRECTNESS_WEIGHT),
                new GradingRubric.Criterion("code_quality", "Code quality",
                        "Evaluate readability, naming, structure and maintainability.", QUALITY_WEIGHT)),
                List.of(
                        new GradingRubric.InstructionSection("execution_evidence", "Execution evidence",
                                "Use the supplied sandbox evidence as facts. Do not claim that an unexecuted test passed."),
                        new GradingRubric.InstructionSection("partial_credit", "Partial credit",
                                "Recognize partial credit against each criterion even when some tests fail."),
                        new GradingRubric.InstructionSection("feedback", "Feedback",
                                "Give concise, actionable feedback grounded in the evidence without providing a replacement solution.")));
    }
}
