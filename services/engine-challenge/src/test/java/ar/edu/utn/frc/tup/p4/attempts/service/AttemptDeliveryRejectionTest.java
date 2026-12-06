package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Covers identity and route validation before submissions are redirected to content services. */
@ExtendWith(MockitoExtension.class)
class AttemptDeliveryRejectionTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();

    @Mock private AttemptRepository attempts;
    @Mock private ChallengeRepository challenges;

    private AttemptDeliveryRejection rejection;
    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        rejection = new AttemptDeliveryRejection(attempts, challenges);
        attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .build();
    }

    @Test
    void rejectsUnknownAttemptBeforeReadingChallenge() {
        when(attempts.findByIdAndOrganizationIdForUpdate(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> rejection.reject(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);

        verify(challenges, never()).findById(CHALLENGE_ID);
    }

    @Test
    void rejectsAnotherStudentsAttemptBeforeReadingChallenge() {
        when(attempts.findByIdAndOrganizationIdForUpdate(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> rejection.reject(CHALLENGE_ID, ATTEMPT_ID, UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptOwnershipException.class);

        verify(challenges, never()).findById(CHALLENGE_ID);
    }

    @Test
    void hidesAttemptWhenRouteChallengeDoesNotMatch() {
        UUID anotherChallenge = UUID.randomUUID();
        when(attempts.findByIdAndOrganizationIdForUpdate(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> rejection.reject(anotherChallenge, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);

        verify(challenges, never()).findById(CHALLENGE_ID);
    }

    @Test
    void reportsMissingChallengeAfterIdentityValidation() {
        when(attempts.findByIdAndOrganizationIdForUpdate(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> rejection.reject(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    void directsPracticalDeliveryToPracticalContentService() {
        stubChallenge(ChallengeType.PRACTICAL);

        assertThatThrownBy(() -> rejection.reject(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(PracticalDeliveryNotSupportedException.class);
    }

    @Test
    void directsTheoreticalDeliveryToTheoreticalContentService() {
        stubChallenge(ChallengeType.THEORETICAL);

        assertThatThrownBy(() -> rejection.reject(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(TheoreticalDeliveryNotSupportedException.class);
    }

    private void stubChallenge(ChallengeType type) {
        ChallengeEntity challenge = new ChallengeEntity();
        challenge.setId(CHALLENGE_ID);
        challenge.setType(type);
        when(attempts.findByIdAndOrganizationIdForUpdate(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
    }
}
