package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.shared.error.MissingEventOrganizationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Checks that an incoming event carries the organization of the row it names. */
public class EventOrganizationGuard {

    /** Challenges named by content events. */
    private final ChallengeRepository challenges;
    /** Attempts named by attempt and Accounting events. */
    private final AttemptRepository attempts;

    /** Creates the guard.
     * @param challengeRepository challenges named by content events
     * @param attemptRepository attempts named by attempt events
     */
    public EventOrganizationGuard(ChallengeRepository challengeRepository, AttemptRepository attemptRepository) {
        this.challenges = challengeRepository;
        this.attempts = attemptRepository;
    }

    /** Rejects an event about a challenge of another organization.
     * @param envelope parsed event envelope
     * @param challengeId challenge the event names
     */
    public void requireChallenge(JsonNode envelope, UUID challengeId) {
        UUID eventOrganization = organizationOf(envelope);
        challenges.findById(challengeId).ifPresent(challenge -> require(eventOrganization, challenge.getOrganizationId()));
    }

    /** Rejects an event about an attempt of another organization.
     * @param envelope parsed event envelope
     * @param attemptId attempt the event names
     */
    public void requireAttempt(JsonNode envelope, UUID attemptId) {
        UUID eventOrganization = organizationOf(envelope);
        attempts.findById(attemptId).ifPresent(attempt -> require(eventOrganization, attempt.getOrganizationId()));
    }

    private UUID organizationOf(JsonNode envelope) {
        JsonNode organization = envelope.path("organization_id");
        if (organization.isMissingNode() || organization.isNull()) {
            throw new MissingEventOrganizationException("Event organization_id is missing");
        }
        String text = organization.asText();
        try {
            UUID parsed = UUID.fromString(text);
            if (!parsed.toString().equalsIgnoreCase(text)) {
                throw new MissingEventOrganizationException("Event organization_id is invalid");
            }
            return parsed;
        } catch (IllegalArgumentException malformed) {
            throw new MissingEventOrganizationException("Event organization_id is invalid", malformed);
        }
    }

    private void require(UUID eventOrganization, UUID owner) {
        if (!eventOrganization.equals(owner)) {
            throw new IllegalArgumentException("Event organization does not match the organization of its row");
        }
    }
}
