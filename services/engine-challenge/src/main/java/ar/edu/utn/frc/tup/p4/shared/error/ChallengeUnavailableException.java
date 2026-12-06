package ar.edu.utn.frc.tup.p4.shared.error;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Indicates that a challenge cannot currently be started. */
public class ChallengeUnavailableException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Challenge rejected by the opening gate, when known. */
    private final UUID challengeId;
    /** State of the challenge when it was rejected, when known. */
    private final ChallengeStatus challengeStatus;
    /** Archival timestamp of the challenge, when it is archived. */
    private final LocalDateTime archivedAt;

    /** Creates the error with the challenge state and archival timestamp.
     * @param rejectedChallengeId challenge rejected by the opening gate
     * @param currentStatus current challenge state
     * @param archivedTimestamp archival timestamp, null when not archived
     */
    public ChallengeUnavailableException(UUID rejectedChallengeId, ChallengeStatus currentStatus,
            LocalDateTime archivedTimestamp) {
        super("CHALLENGE_UNAVAILABLE", HttpStatus.CONFLICT,
                "Challenge is not published or is archived");
        this.challengeId = rejectedChallengeId;
        this.challengeStatus = currentStatus;
        this.archivedAt = archivedTimestamp;
    }

    /** @return challenge identity rejected by the opening gate */
    public UUID getChallengeId() {
        return challengeId;
    }

    /** @return current challenge state */
    public ChallengeStatus getChallengeStatus() {
        return challengeStatus;
    }

    /** @return archival timestamp, when one exists */
    public LocalDateTime getArchivedAt() {
        return archivedAt;
    }
}
