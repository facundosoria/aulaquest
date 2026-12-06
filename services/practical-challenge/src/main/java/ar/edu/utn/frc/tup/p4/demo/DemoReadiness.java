package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import java.time.Duration;

/**
 * Waits for a seeded challenge to be generated. The template repository is created in the background, so the
 * seeders wait for the challenge to be READY before they commit its template.
 */
@SuppressWarnings("PMD.CommentSize")
final class DemoReadiness {

    /**
     * Longest wait for the background generation of the template repository.
     */
    private static final Duration READY_TIMEOUT = Duration.ofSeconds(30);

    /**
     * Pause between two reads of the provisioning state.
     */
    private static final long POLL_MILLIS = 50L;

    private DemoReadiness() {
    }

    /**
     * Waits until a challenge is READY.
     * @param challenges reads the provisioning state
     * @param challengeId the challenge to wait for
     * @throws IllegalStateException when the challenge fails, or is not READY in time
     */
    static void await(PracticalChallengeJpaRepository challenges, String challengeId) {
        long deadline = System.nanoTime() + READY_TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            ProvisioningStatus status = challenges.findById(challengeId)
                    .map(challenge -> challenge.getProvisioningStatus()).orElse(null);
            if (status == null || status == ProvisioningStatus.READY) {
                return;
            }
            if (status == ProvisioningStatus.FAILED) {
                throw new IllegalStateException("The demo challenge " + challengeId + " could not be provisioned");
            }
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while seeding the demo challenge", interrupted);
            }
        }
        throw new IllegalStateException("The demo challenge " + challengeId + " was not READY after " + READY_TIMEOUT);
    }
}
