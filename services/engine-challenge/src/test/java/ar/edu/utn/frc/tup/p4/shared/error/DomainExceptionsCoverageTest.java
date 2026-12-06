package ar.edu.utn.frc.tup.p4.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Unit tests verifying RFC 7807 domain exception constructors, HTTP status mappings,
 * and property accessors across shared error representations.
 */
class DomainExceptionsCoverageTest {

    @Test
    @DisplayName("ActiveAttemptExistsException and AttemptAlreadyClosedException: verify constructors")
    void attemptLifecycleExceptionsExposeProperties() {
        ActiveAttemptExistsException activeWithoutCause = new ActiveAttemptExistsException();
        assertThat(activeWithoutCause.getCode()).isEqualTo("ACTIVE_ATTEMPT_EXISTS");
        assertThat(activeWithoutCause.getStatus()).isEqualTo(HttpStatus.CONFLICT);

        RuntimeException cause = new RuntimeException("unique constraint");
        ActiveAttemptExistsException activeWithCause = new ActiveAttemptExistsException(cause);
        assertThat(activeWithCause.getCause()).isEqualTo(cause);

        UUID attemptId = UUID.randomUUID();
        AttemptAlreadyClosedException closed = new AttemptAlreadyClosedException(attemptId, AttemptStatus.COMPLETED);
        assertThat(closed.getCode()).isEqualTo("ATTEMPT_ALREADY_CLOSED");
        assertThat(closed.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(closed.getMessage()).contains(attemptId.toString());
        assertThat(closed.getMessage()).contains(AttemptStatus.COMPLETED.name());
    }

    @Test
    @DisplayName("Challenge availability exceptions: verify constructors and error codes")
    void challengeAvailabilityExceptionsExposeProperties() {
        UUID challengeId = UUID.randomUUID();
        LocalDateTime archivedAt = LocalDateTime.now().minusDays(1);
        ChallengeUnavailableException unavail =
                new ChallengeUnavailableException(challengeId, ChallengeStatus.PUBLISHED, archivedAt);
        assertThat(unavail.getCode()).isEqualTo("CHALLENGE_UNAVAILABLE");
        assertThat(unavail.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(unavail.getChallengeId()).isEqualTo(challengeId);
        assertThat(unavail.getChallengeStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(unavail.getArchivedAt()).isEqualTo(archivedAt);

        ChallengeVersionUnavailableException versionUnavail = new ChallengeVersionUnavailableException();
        assertThat(versionUnavail.getCode()).isEqualTo("CHALLENGE_VERSION_UNAVAILABLE");
        assertThat(versionUnavail.getStatus()).isEqualTo(HttpStatus.CONFLICT);

        ChallengeVersionNotFoundException notFound = new ChallengeVersionNotFoundException("missing version");
        ChallengeVersionUnavailableException versionWithCause = new ChallengeVersionUnavailableException(notFound);
        assertThat(versionWithCause.getCause()).isEqualTo(notFound);
    }
}
