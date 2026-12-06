package com.utn.socialnotifications.chat.conversation;

/**
 * Result of asking whether two people may open a direct room.
 */
public final class OpenOutcome {

    /** Kind of room this pair would be, when the roles match a rule. */
    private final RoomKind storedKind;

    /** Plan when the room may be opened. Null when denied. */
    private final DirectPlan storedPlan;

    /** Why the room was denied. Null when allowed. */
    private final DenyReason storedReason;

    /**
     * Creates an outcome.
     *
     * @param roomKind kind, when known.
     * @param roomPlan plan, when allowed.
     * @param denyReason reason, when denied.
     */
    private OpenOutcome(final RoomKind roomKind, final DirectPlan roomPlan, final DenyReason denyReason) {
        this.storedKind = roomKind;
        this.storedPlan = roomPlan;
        this.storedReason = denyReason;
    }

    /**
     * Allowed room.
     *
     * @param roomPlan plan to persist.
     * @return an allowed outcome.
     */
    public static OpenOutcome allowed(final DirectPlan roomPlan) {
        return new OpenOutcome(roomPlan.kind(), roomPlan, null);
    }

    /**
     * Denied room. The kind stays so an existing row can still be found.
     *
     * @param roomKind kind, or null when the pair matches no rule.
     * @param denyReason why it was denied.
     * @return a denied outcome.
     */
    public static OpenOutcome denied(final RoomKind roomKind, final DenyReason denyReason) {
        return new OpenOutcome(roomKind, null, denyReason);
    }

    /**
     * Returns whether the room may be created.
     *
     * @return true when {@link #plan()} is present.
     */
    public boolean isAllowed() {
        return storedPlan != null;
    }

    /**
     * Gets the kind when the pair matches a rule.
     *
     * @return kind, or null.
     */
    public RoomKind kind() {
        return storedKind;
    }

    /**
     * Gets the plan.
     *
     * @return plan, or null when denied.
     */
    public DirectPlan plan() {
        return storedPlan;
    }

    /**
     * Gets the denial.
     *
     * @return reason, or null when allowed.
     */
    public DenyReason reason() {
        return storedReason;
    }
}
