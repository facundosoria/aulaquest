package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Checks the challenge and variant ids of the submission metadata.
 */
class AttemptSubmissionContextQueryTest {

    /** Motor challenge id shared by the pool. */
    private static final String MOTOR_CHALLENGE_ID = "challenge-1";

    /** Row id of the variant the attempt was drawn to. */
    private static final String VARIANT_ID = "variant-1";

    /** Attempt identifier used by the stubs. */
    private static final String ATTEMPT_ID = "attempt-1";

    /** Teacher caller used by the stubs. */
    private static final String TEACHER_ID = "teacher-1";

    /** Creation instant used by the stubs. */
    private static final Instant CREATED = Instant.parse("2026-09-17T12:00:00Z");

    /** Correction access policy stub. */
    private final CorrectionQueryService access = mock(CorrectionQueryService.class);

    /** Submission read policy stub. */
    private final SubmissionReadPolicy policy = mock(SubmissionReadPolicy.class);

    /** Template binding repository stub. */
    private final AttemptTemplateBindingJpaRepository bindings =
            mock(AttemptTemplateBindingJpaRepository.class);

    /** Attempt repository stub. */
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    /** Query under test. */
    private final AttemptSubmissionContextQuery query =
            new AttemptSubmissionContextQuery(access, policy, bindings, attempts);

    @Test
    void anAttemptOnAVariantRowReportsThePoolIdAndTheDrawnVariant() {
        AttemptEntity attempt = attemptOn(VARIANT_ID, MOTOR_CHALLENGE_ID);
        when(access.authorizedAttempt(ATTEMPT_ID, TEACHER_ID, false, false)).thenReturn(attempt);
        when(policy.configuration(attempt)).thenReturn(Optional.empty());

        AttemptSubmissionResponse metadata = query.read(ATTEMPT_ID, TEACHER_ID, false, false).metadata();

        assertEquals(MOTOR_CHALLENGE_ID, metadata.challengeId());
        assertEquals(VARIANT_ID, metadata.variantId());
    }

    @Test
    void anAttemptWithoutAPoolReportsItsOwnIdAsTheVariant() {
        AttemptEntity attempt = attemptOn(MOTOR_CHALLENGE_ID, null);
        when(access.authorizedAttempt(ATTEMPT_ID, TEACHER_ID, false, false)).thenReturn(attempt);
        when(policy.configuration(attempt)).thenReturn(Optional.empty());

        AttemptSubmissionResponse metadata = query.read(ATTEMPT_ID, TEACHER_ID, false, false).metadata();

        assertEquals(MOTOR_CHALLENGE_ID, metadata.challengeId());
        assertEquals(MOTOR_CHALLENGE_ID, metadata.variantId());
    }

    @Test
    void aReviewReadUsesTheTeacherWithoutTheRequestOrganization() {
        AttemptEntity attempt = attemptOn(MOTOR_CHALLENGE_ID, null);
        when(access.authorizedAttemptForReview(ATTEMPT_ID, TEACHER_ID)).thenReturn(attempt);
        when(policy.configuration(attempt)).thenReturn(Optional.empty());

        AttemptSubmissionResponse metadata = query.readForReview(ATTEMPT_ID, TEACHER_ID).metadata();

        assertEquals(MOTOR_CHALLENGE_ID, metadata.challengeId());
        org.mockito.Mockito.verify(access).authorizedAttemptForReview(ATTEMPT_ID, TEACHER_ID);
        org.mockito.Mockito.verify(access, org.mockito.Mockito.never())
                .authorizedAttempt(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    private static AttemptEntity attemptOn(String rowId, String motorChallengeId) {
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder()
                        .id(rowId)
                        .challengeId(motorChallengeId)
                        .build())
                .creationDatetime(CREATED)
                .build();
    }
}
