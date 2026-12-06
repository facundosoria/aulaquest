package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

/**
 * One way the grading content of a challenge breaks the contract the Sandbox enforces when it grades.
 *
 * @param code stable code of the problem, for logs and tests
 * @param message what is wrong and how to repair it, written for the teacher (Spanish copy)
 * @param path the file the problem is about, so a save answers where the teacher has to look
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingContractProblem(String code, String message, String path) {

    /** {@code tests/grading.yml} cannot be read as a grading descriptor. */
    public static final String DESCRIPTOR_UNREADABLE = "GRADING_DESCRIPTOR_UNREADABLE";

    /** {@code tests/composition-evaluation.json} or the composition manifest cannot be read. */
    public static final String COMPOSITION_UNREADABLE = "GRADING_COMPOSITION_UNREADABLE";

    /** The composition selects components to grade but {@code grading.yml} declares no suite. No check reports it any
     * more: such a challenge is published with the {@code COMPONENT_NOT_SCORED} warning of the composition. */
    public static final String SUITES_EMPTY = "GRADING_SUITES_EMPTY";

    /** The composition is graded but {@code grading.yml} has no {@code suite_to_component}. */
    public static final String MAPPING_MISSING = "GRADING_SUITE_MAPPING_MISSING";

    /** {@code suite_to_component} is present but the challenge has no composition evaluation. */
    public static final String MAPPING_WITHOUT_EVALUATION = "GRADING_SUITE_MAPPING_WITHOUT_EVALUATION";

    /** {@code suite_to_component} names a suite {@code grading.yml} does not declare. */
    public static final String MAPPING_UNKNOWN_SUITE = "GRADING_SUITE_MAPPING_UNKNOWN_SUITE";

    /** A suite of {@code grading.yml} is absent from {@code suite_to_component}. */
    public static final String MAPPING_INCOMPLETE = "GRADING_SUITE_MAPPING_INCOMPLETE";

    /** A suite points to a component the composition does not declare. */
    public static final String COMPONENT_UNKNOWN = "GRADING_SUITE_COMPONENT_UNKNOWN";

    /** A suite points to a declared component that is not selected to be graded. */
    public static final String COMPONENT_NOT_SELECTED = "GRADING_SUITE_COMPONENT_NOT_SELECTED";

    /** {@code grading.yml} declares no profile. */
    public static final String PROFILE_MISSING = "GRADING_PROFILE_MISSING";

    /** No profile can be resolved for the dispatch of the challenge. */
    public static final String PROFILE_UNRESOLVED = "GRADING_PROFILE_UNRESOLVED";

    /** A challenge created with a web stack has no composition component with that stack, so it is never run. */
    public static final String WEB_STACK_NOT_COMPOSED = "GRADING_WEB_STACK_NOT_COMPOSED";

    /** The deployment cannot send component stacks, so a challenge created with a web stack would run as a console. */
    public static final String WEB_STACK_NOT_DISPATCHED = "GRADING_WEB_STACK_NOT_DISPATCHED";

    /** Selected components are graded with different profiles but one of them has no {@code source_root}. */
    public static final String COMPONENT_SOURCE_ROOT_MISSING = "GRADING_COMPONENT_SOURCE_ROOT_MISSING";

    /** Selected components are graded with different profiles and are more than the Sandbox grades. */
    public static final String COMPONENT_LIMIT_EXCEEDED = "GRADING_COMPONENT_LIMIT_EXCEEDED";

    /** A selected component has no stack although it runs a language other than the challenge's. */
    public static final String COMPONENT_STACK_REQUIRED = "GRADING_COMPONENT_STACK_REQUIRED";

    /** Selected components resolve to different profiles but this deployment does not send component stacks. */
    public static final String COMPONENT_STACKS_NOT_DISPATCHED = "GRADING_COMPONENT_STACKS_NOT_DISPATCHED";

    /** {@code grading.yml} declares a profile other than the one Practical dispatches. */
    public static final String PROFILE_MISMATCH = "GRADING_PROFILE_MISMATCH";

    /**
     * Creates a problem about {@code tests/grading.yml}, where every rule but the composition files reports.
     * @param problemCode stable code of the problem
     * @param problemMessage what is wrong and how to repair it
     */
    public GradingContractProblem(String problemCode, String problemMessage) {
        this(problemCode, problemMessage, GradingDescriptor.PATH);
    }

    /**
     * The problem as one line of the list a rejected save answers.
     * @return the path of the file the problem is about, followed by the message
     */
    public String asMissingPiece() {
        return path + ": " + message;
    }
}
