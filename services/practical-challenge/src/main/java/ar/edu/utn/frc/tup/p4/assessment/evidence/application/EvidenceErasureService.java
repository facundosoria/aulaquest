package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceErasureException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceErasureRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Set;
import java.util.UUID;

/** ADMIN-only single-event command (EVS-004); no free text may enter the audit. */
@Service
@RequiredArgsConstructor
public class EvidenceErasureService {

    /** Controlled explanations avoid repeating the removed secret. */
    private static final Set<String> REASONS = Set.of(
            "CREDENTIAL_EXPOSURE", "PERSONAL_DATA_EXPOSURE", "SENSITIVE_DATA_EXPOSURE");

    /** Audit-first storage command. */
    private final EvidenceErasureRepository repository;

    /** Persisted owner of the evidence being erased. */
    private final AttemptJpaRepository attempts;

    /** Organization check shared with the attempt and evidence read paths. */
    private final OrganizationAccess organizationAccess;

    /**
     * Erases exactly one content-bearing event, preserving its original proofs.
     * @param attemptId the owning attempt
     * @param eventId the target event
     * @param actorId authenticated gateway principal, never a body field
     * @param reason mandatory controlled explanation
     * @return the immutable audit event identifier
     */
    @PreAuthorize("hasRole('ADMIN')")
    public UUID erase(UUID attemptId, UUID eventId, String actorId, String reason) {
        if (reason == null || !REASONS.contains(reason)) {
            throw new EvidenceErasureException(EvidenceErasureException.Code.INVALID_REASON);
        }
        AttemptEntity attempt = attempts.findById(attemptId.toString())
                .orElseThrow(() -> organizationAccess.missingResource(
                        new EvidenceAttemptNotFoundException(attemptId.toString())));
        organizationAccess.requireAttempt(attempt);
        return repository.erase(attemptId, eventId, actorId, reason);
    }
}
