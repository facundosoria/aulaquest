package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Whether one concrete challenge can be created: a challenge type of a language with one frontend and one
 * persistence. It is the answer challenge creation itself gives, so a client can offer exactly the combinations
 * that will be accepted.
 * @param challengeType the challenge type, spelled as the {@code type} of a creation request
 * @param frontendKind the frontend next to the backend language, lowercase like the available frontend kinds
 * @param persistenceKind the application persistence, {@code none} or {@code h2}
 * @param available whether creation accepts the combination in this deployment
 * @param availabilityReason why it is not accepted, null when it is
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalChallengeTypeAvailabilityResponse(
        @JsonProperty("challenge_type") String challengeType,
        @JsonProperty("frontend_kind") String frontendKind,
        @JsonProperty("persistence_kind") String persistenceKind,
        @JsonProperty("available") boolean available,
        @JsonProperty("availability_reason") String availabilityReason) {

    /** Persistence of a combination with none. */
    public static final String NO_PERSISTENCE = "none";

    /**
     * Describes a combination without application persistence.
     * @param initialType the challenge type
     * @param initialFrontend the frontend
     * @param initialAvailable whether creation accepts it
     * @param initialReason why it is not accepted, null when it is
     */
    public PracticalChallengeTypeAvailabilityResponse(String initialType, String initialFrontend,
            boolean initialAvailable, String initialReason) {
        this(initialType, initialFrontend, NO_PERSISTENCE, initialAvailable, initialReason);
    }
}
