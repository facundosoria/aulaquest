package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

/**
 * The flag codes of CON-501. On the wire a code stays a String: a consumer that
 * receives an unknown code must show it verbatim, so this enum is only the set
 * the evaluator can produce, never the accepted input.
 */
@SuppressWarnings("PMD.CommentSize")
public enum FlagCode {
    /** A chain verdict of BREAK or a rejected batch (TML-010). */
    CHAIN_BREAK(FlagCategory.EVIDENCE_INTEGRITY),
    /** Another TPI extension saw the capture extension disabled; firm evidence. */
    CAPTURE_DISABLED(FlagCategory.EVIDENCE_INTEGRITY),
    /** The capture went silent while files kept changing; may be automatic writes, so only a review signal. */
    CAPTURE_LOST_WHILE_FILES_CHANGED(FlagCategory.REVIEW_SIGNAL),
    /** An unreconciled gap (TML-011). */
    UNEXPLAINED_GAP(FlagCategory.TECHNICAL_NOTE),
    /** An accepted push with no preceding client telemetry (TML-012). */
    PUSH_WITHOUT_TELEMETRY(FlagCategory.REVIEW_SIGNAL),
    /** A large paste close to a correlated AI response (TML-013). */
    PASTE_BURST_VS_AI(FlagCategory.REVIEW_SIGNAL),
    /** A batch skew above the threshold (TML-014). */
    CLOCK_SKEW(FlagCategory.TECHNICAL_NOTE),
    /** Push diff lines not explained by edit events (TML-015). */
    UNEXPLAINED_DIFF_LINES(FlagCategory.REVIEW_SIGNAL),
    /** A reported image digest outside the challenge stack (TML-016). */
    IMAGE_DIGEST_MISMATCH(FlagCategory.EVIDENCE_INTEGRITY),
    /** A supersession that changed the install id (TML-017); a new machine can hide the work of another. */
    DEVICE_CHANGED(FlagCategory.REVIEW_SIGNAL),
    /** Egress blocked to a destination host (TML-018). */
    EGRESS_BLOCKED(FlagCategory.TECHNICAL_NOTE),
    /** Egress blocked to a host on the configured list of AI assistants and code-sharing sites. */
    EGRESS_TO_WATCHED_HOST(FlagCategory.REVIEW_SIGNAL),
    /** A large paste whose text was never copied inside the editor. */
    EXTERNAL_PASTE(FlagCategory.REVIEW_SIGNAL),
    /** A large outside paste right after the app regained focus from a long absence. */
    PASTE_AFTER_FOCUS_LOSS(FlagCategory.REVIEW_SIGNAL),
    /** A large block of text that entered the editor with no keyboard paste (drag and drop, menu, command). */
    LARGE_INSERTION(FlagCategory.REVIEW_SIGNAL),
    /** The outside text of the attempt, pastes plus insertions, adds up over a configured total. */
    CUMULATIVE_EXTERNAL_PASTE(FlagCategory.REVIEW_SIGNAL),
    /** The same outside text pasted by two students of the same challenge and course. */
    SHARED_EXTERNAL_PASTE(FlagCategory.REVIEW_SIGNAL),
    /** The same device key used by two students of the same challenge and course. */
    SHARED_DEVICE(FlagCategory.REVIEW_SIGNAL),
    /** Many characters added and almost none removed; an uncalibrated heuristic, off by default. */
    LINEAR_AUTHORSHIP(FlagCategory.REVIEW_SIGNAL),
    /** A large body of code whose first run succeeds; an uncalibrated heuristic, off by default. */
    FIRST_RUN_SUCCESS(FlagCategory.REVIEW_SIGNAL),
    /** A writing burst with no paste right after a long absence; an uncalibrated heuristic, off by default. */
    RETURN_THEN_BURST(FlagCategory.REVIEW_SIGNAL),
    /** One edit that adds a large block of code with no paste explaining it. */
    SUDDEN_COMPLETION(FlagCategory.REVIEW_SIGNAL),
    /** A stretch of edits that adds more characters per minute than a person types. */
    TYPING_PACE_EXCEEDED(FlagCategory.REVIEW_SIGNAL),
    /** A long question that asks for the solution, probably the statement handed to the assistant; off by default. */
    DELEGATED_STATEMENT(FlagCategory.REVIEW_SIGNAL),
    /** A request from an AI client that is not one the platform provides; off by default. */
    AI_REQUEST_UNRECOGNIZED_CLIENT(FlagCategory.REVIEW_SIGNAL),
    /** Copilot configuration files written in the workspace after the template was loaded; off by default. */
    COPILOT_CUSTOMIZATION_IN_WORKSPACE(FlagCategory.REVIEW_SIGNAL),
    /** An agent edit undone and then replaced by outside text; off by default. */
    AGENT_REVERT_THEN_PASTE(FlagCategory.REVIEW_SIGNAL),
    /** An agent edit kept right before the delivery; off by default. */
    LATE_AGENT_COMPLETION(FlagCategory.REVIEW_SIGNAL),
    /** Many runs launched by the agent, a loop of edit and test; off by default. */
    AGENT_TEST_LOOP(FlagCategory.REVIEW_SIGNAL),
    /** The same question asked by two students of the same challenge and course; off by default. */
    SHARED_PROMPT(FlagCategory.REVIEW_SIGNAL);

    /** How the flag is presented. */
    private final FlagCategory presentation;

    FlagCode(FlagCategory flagCategory) {
        this.presentation = flagCategory;
    }

    /**
     * Whether a flag code counts toward the review priority of an attempt: the behavior signals, plus
     * {@link #CHAIN_BREAK}, which stays an evidence-integrity notice but makes the whole record worth
     * opening. Unknown codes received as text never count.
     * @param code the flag code as it travels on the wire
     * @return true when the code raises the priority of the attempt
     */
    public static boolean countsForReviewPriority(String code) {
        for (FlagCode known : values()) {
            if (known.name().equals(code)) {
                return known.presentation == FlagCategory.REVIEW_SIGNAL || known == CHAIN_BREAK;
            }
        }
        return false;
    }

    /**
     * The presentation category of this code.
     * @return the category
     */
    public FlagCategory category() {
        return presentation;
    }
}
