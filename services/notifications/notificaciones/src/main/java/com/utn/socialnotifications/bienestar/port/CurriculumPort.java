package com.utn.socialnotifications.bienestar.port;

import java.util.Optional;
import java.util.UUID;

/**
 * Access to the curriculum: where a challenge lives and how many mandatory challenges the student
 * still has available.
 *
 * <p>Interim state: no domain publishes this data yet, so the only implementation is simulated and
 * driven by configuration. When the courses domain confirms the contract, a real adapter replaces it
 * and this interface does not change.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface CurriculumPort {

    /**
     * Locates the course of a challenge and whether the challenge was mandatory.
     *
     * @param challengeId challenge identifier.
     * @return placement, or empty when the mapping is not known yet.
     */
    Optional<ChallengePlacement> locate(String challengeId);

    /**
     * Counts the challenges available to one student today.
     *
     * @param courseId course identifier.
     * @param studentId student identifier.
     * @return availability, or empty when the data is not known yet.
     */
    Optional<ProgressAvailability> availableFor(UUID courseId, UUID studentId);

    /**
     * Placement of a challenge inside the roadmap.
     *
     * @param courseId course that owns the challenge.
     * @param mandatory true when the challenge is mandatory.
     */
    record ChallengePlacement(UUID courseId, boolean mandatory) {
    }

    /**
     * Challenges available to one student today, counted only with what is already unlocked.
     *
     * @param mandatoryCompleted mandatory challenges already completed.
     * @param mandatoryAvailable mandatory challenges available today.
     * @param optionalAvailable optional challenges available today.
     */
    record ProgressAvailability(int mandatoryCompleted, int mandatoryAvailable, int optionalAvailable) {
    }
}
