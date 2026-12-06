package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.util.UUID;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceErasureException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceErasureRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that evidence erasure only accepts controlled reason codes (EVS-004).
 */
@ExtendWith(MockitoExtension.class)
class EvidenceErasureServiceTest {

    @Mock
    private EvidenceErasureRepository repository;

    @Mock
    private AttemptJpaRepository attempts;

    @Mock
    private OrganizationAccess organizationAccess;

    private EvidenceErasureService service;

    @BeforeEach
    void setUp() {
        service = new EvidenceErasureService(repository, attempts, organizationAccess);
    }

    @Test
    void throwsWhenReasonIsNull() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String actorId = "admin-1";

        EvidenceErasureException exception = assertThrows(EvidenceErasureException.class,
                () -> service.erase(attemptId, eventId, actorId, null));

        assertEquals(EvidenceErasureException.Code.INVALID_REASON, exception.code());
    }

    @Test
    void throwsWhenReasonIsEmpty() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String actorId = "admin-1";

        EvidenceErasureException exception = assertThrows(EvidenceErasureException.class,
                () -> service.erase(attemptId, eventId, actorId, ""));

        assertEquals(EvidenceErasureException.Code.INVALID_REASON, exception.code());
    }

    @Test
    void throwsWhenReasonIsNotControlled() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String actorId = "admin-1";

        EvidenceErasureException exception = assertThrows(EvidenceErasureException.class,
                () -> service.erase(attemptId, eventId, actorId, "MY_OWN_REASON"));

        assertEquals(EvidenceErasureException.Code.INVALID_REASON, exception.code());
    }

    @Test
    void erasesWithCredentialExposureReason() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String actorId = "admin-1";
        UUID expectedAuditId = UUID.randomUUID();
        targetAttempt(attemptId);
        when(repository.erase(attemptId, eventId, actorId, "CREDENTIAL_EXPOSURE")).thenReturn(expectedAuditId);

        UUID result = service.erase(attemptId, eventId, actorId, "CREDENTIAL_EXPOSURE");

        assertEquals(expectedAuditId, result);
        verify(repository).erase(attemptId, eventId, actorId, "CREDENTIAL_EXPOSURE");
    }

    @Test
    void erasesWithPersonalDataExposureReason() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String actorId = "admin-1";
        UUID expectedAuditId = UUID.randomUUID();
        targetAttempt(attemptId);
        when(repository.erase(attemptId, eventId, actorId, "PERSONAL_DATA_EXPOSURE")).thenReturn(expectedAuditId);

        UUID result = service.erase(attemptId, eventId, actorId, "PERSONAL_DATA_EXPOSURE");

        assertEquals(expectedAuditId, result);
        verify(repository).erase(attemptId, eventId, actorId, "PERSONAL_DATA_EXPOSURE");
    }

    @Test
    void erasesWithSensitiveDataExposureReason() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String actorId = "admin-1";
        UUID expectedAuditId = UUID.randomUUID();
        targetAttempt(attemptId);
        when(repository.erase(attemptId, eventId, actorId, "SENSITIVE_DATA_EXPOSURE")).thenReturn(expectedAuditId);

        UUID result = service.erase(attemptId, eventId, actorId, "SENSITIVE_DATA_EXPOSURE");

        assertEquals(expectedAuditId, result);
        verify(repository).erase(attemptId, eventId, actorId, "SENSITIVE_DATA_EXPOSURE");
    }

    @Test
    void doesNotCallRepositoryWhenReasonIsInvalid() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String actorId = "admin-1";

        assertThrows(EvidenceErasureException.class,
                () -> service.erase(attemptId, eventId, actorId, "HACKED"));

        verify(repository, org.mockito.Mockito.never()).erase(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private void targetAttempt(UUID attemptId) {
        AttemptEntity attempt = AttemptEntity.builder().id(attemptId.toString()).build();
        when(attempts.findById(attemptId.toString())).thenReturn(Optional.of(attempt));
    }
}
