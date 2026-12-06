package ar.edu.utn.frc.tup.p4.enums;

/**
 * Type of practical challenge supported by the domain. Each type declares
 * how it is solved ({@link ResolutionMode}) and whether it has a working flow
 * yet: a type without one is rejected at creation, before any repository is
 * created for it.
 */
public enum ChallengeType {

    /**
     * Algorithm challenge evaluated through automatic input/output
     * tests.
     */
    ALGORITHMS_WITH_AUTOMATIC_TESTS(ResolutionMode.WORKSPACE, true),

    /**
     * Challenge focused on improving existing code without changing its
     * externally observable behavior.
     */
    REFACTORING(ResolutionMode.WORKSPACE, true),

    /**
     * Time-boxed challenge that must be completed before its deadline.
     */
    TIMED_HACKATHON(ResolutionMode.WORKSPACE, false),

    /**
     * Challenge that evaluates architecture or microservice models.
     */
    ARCHITECTURE_AND_MICROSERVICES_MODELING(ResolutionMode.WORKSPACE, true),

    /**
     * Challenge where the student completes missing source-code blocks,
     * solved in the browser.
     */
    CODE_COMPLETION(ResolutionMode.INLINE, true),

    /**
     * Challenge where the student locates the defective lines of a given
     * code, solved in the browser. Fixing the bug is out of its scope.
     */
    BUG_HUNTING(ResolutionMode.INLINE, true),

    /**
     * Challenge where the student fixes a bug planted in a given code, solved
     * in the workspace. Hidden tests fail with the original code, and the
     * student passes when every test that failed with it passes.
     */
    BUG_FIXING(ResolutionMode.WORKSPACE, true),

    /**
     * Challenge where the student reviews code from a simulated peer.
     */
    VIRTUAL_PEER_CODE_REVIEW(ResolutionMode.INLINE, true),

    /**
     * Casual grid game where the student pushes a box to a goal and unlocks
     * gates by solving code snippets. It is played through its own Sokoban
     * subsystem; for creation and attempts it keeps the workspace flow.
     */
    SOKOBAN_CODE_GATES(ResolutionMode.WORKSPACE, true),

    /**
     * Challenge where the student writes an SQL script in the browser (a
     * query, a data change or a table definition, in the SQL Server dialect).
     * The script runs on the server against fresh in-memory databases and its
     * result is compared with the reference solution.
     */
    SQL_QUERY(ResolutionMode.INLINE, true);

    /**
     * How a challenge of this type is solved.
     */
    private final ResolutionMode mode;

    /**
     * Whether this type has a working flow.
     */
    private final boolean flowSupported;

    ChallengeType(ResolutionMode resolution, boolean hasFlow) {
        this.mode = resolution;
        this.flowSupported = hasFlow;
    }

    /**
     * Tells how a challenge of this type is solved.
     * @return the resolution mode
     */
    public ResolutionMode resolutionMode() {
        return mode;
    }

    /**
     * Tells whether this type has a working flow and can be created.
     * @return true when the type is supported
     */
    public boolean isSupported() {
        return flowSupported;
    }

    /**
     * Tells whether this type is solved in the browser.
     * @return true for an inline type
     */
    public boolean isInline() {
        return mode == ResolutionMode.INLINE;
    }

    /**
     * Tells whether this type shows one source file graded against an answer
     * key, so it is written in one standalone language. Listed one by one: a
     * new inline type opts in here instead of inheriting the restriction.
     * @return true for BUG_HUNTING and CODE_COMPLETION only
     */
    public boolean isCodeInline() {
        return this == BUG_HUNTING || this == CODE_COMPLETION;
    }

    /**
     * Null-safe {@link #isCodeInline()}, for a type a request may leave out.
     * @param type the challenge type, may be null
     * @return true for bug hunting and code completion, false for null
     */
    public static boolean isCodeInline(ChallengeType type) {
        return type != null && type.isCodeInline();
    }

    /**
     * Tells whether this type never executes the reviewed code. Code inline
     * challenges are graded against an answer key, and VPCR is a review that
     * never runs its diff.
     * @return true for code inline and virtual peer code review
     */
    public boolean isNeverRun() {
        return isCodeInline() || this == VIRTUAL_PEER_CODE_REVIEW;
    }

    /**
     * Null-safe {@link #isNeverRun()}, for a type a request may leave out.
     * @param type the challenge type, may be null
     * @return true for a type that never runs, false for null
     */
    public static boolean isNeverRun(ChallengeType type) {
        return type != null && type.isNeverRun();
    }
}
