package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import java.util.EnumSet;
import java.util.Set;

/**
 * Defines the lifecycle states available for a challenge.
 *
 * <p>Each constant declares which target states it may transition to (State
 * Pattern). The transition rules live here so that adding a new state cannot
 * silently leave an editing guard inconsistent.
 */
public enum ChallengeStatus {

    /** The challenge has not been published. */
    DRAFT,

    /** The challenge is published and available for attempts. */
    PUBLISHED,

    /** The challenge was logically archived. */
    ARCHIVED;

    /** States this status may transition to. */
    private Set<ChallengeStatus> allowed;

    static {
        DRAFT.allowed = EnumSet.of(PUBLISHED, ARCHIVED);
        PUBLISHED.allowed = EnumSet.of(ARCHIVED);
        ARCHIVED.allowed = EnumSet.noneOf(ChallengeStatus.class);
    }

    /**
     * Returns {@code true} when this state may transition to {@code target}.
     *
     * @param target the requested next state
     * @return whether the transition is permitted
     */
    public boolean canTransitionTo(ChallengeStatus target) {
        return allowed.contains(target);
    }
}
