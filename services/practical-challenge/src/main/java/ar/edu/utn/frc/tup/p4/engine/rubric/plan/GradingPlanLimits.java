package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

/** Named bounds shared by plan validation and its additive storage mappings. */
public final class GradingPlanLimits {
    /** Existing challenge and attempt identities. */
    public static final int RESOURCE_ID_LENGTH = 36;
    /** Stable logical item and adapter reference identities. */
    public static final int ITEM_ID_LENGTH = 64;
    /** Authenticated actor identity bound. */
    public static final int ACTOR_ID_LENGTH = 64;
    /** Hex-encoded SHA-256 digest length. */
    public static final int HASH_LENGTH = 64;
    /** Adapter policy version bound. */
    public static final int POLICY_VERSION_LENGTH = 64;
    /** Frozen Git SHA-1 length used by the existing submission contract. */
    public static final int SUBMITTED_SHA_LENGTH = 40;
    /** Persisted source and item-state names. */
    public static final int ITEM_STATE_LENGTH = 24;
    /** Persisted run-state and safe reason names. */
    public static final int RUN_STATE_LENGTH = 32;

    /** Longest text of what a criterion found that is kept for the student. */
    public static final int EVIDENCE_LENGTH = 1000;
    /** Global plan size bound. */
    public static final int MAX_ITEMS = 64;
    /** Hypothetical result sets accepted by one simulation request. */
    public static final int MAX_SIMULATION_CASES = 20;
    /** Largest serialized template document, in characters. */
    public static final int MAX_TEMPLATE_DOCUMENT_LENGTH = 100_000;
    /** Private guidance section bound. */
    public static final int MAX_SECTIONS = 16;
    /** Public item label bound. */
    public static final int MAX_LABEL_LENGTH = 160;
    /** Public item expectation bound. */
    public static final int MAX_DESCRIPTION_LENGTH = 8000;
    /** Adapter parameter count bound. */
    public static final int MAX_PARAMS = 32;
    /** Score and percentage upper bound. */
    public static final int MAX_SCORE = 100;
    /** Whole digits needed for a percentage including 100. */
    public static final int PERCENTAGE_DIGITS = 3;
    /** SQL precision of configured percentages. */
    public static final int PERCENTAGE_PRECISION = 5;
    /** Decimal places of configured percentages. */
    public static final int PERCENTAGE_SCALE = 2;
    /** SQL precision of accepted deterministic measurements. */
    public static final int SCORE_PRECISION = 20;
    /** Supported stored deterministic measurement decimal places. */
    public static final int SCORE_SCALE = 12;

    /** Constants only. */
    private GradingPlanLimits() { }
}
