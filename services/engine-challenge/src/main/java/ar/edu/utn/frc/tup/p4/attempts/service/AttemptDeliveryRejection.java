package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Preserves the Motor endpoint that explicitly rejects student submissions. */
@Service
@RequiredArgsConstructor
public class AttemptDeliveryRejection {
    /** Locked lookup for attempt ownership and route context. */
    private final AttemptRepository attempts;
    /** Challenge type determines the owning content service. */
    private final ChallengeRepository challenges;

    /** Validates request identity, then rejects delivery through Motor.
     * @param challengeId challenge from the route
     * @param attemptId attempt from the route
     * @param studentId authenticated student
     * @param organizationId the student's organization
     * @return never returns; submission belongs to the content service
     */
    @Transactional
    public AttemptEntity reject(UUID challengeId, UUID attemptId, UUID studentId, UUID organizationId) {
        AttemptEntity attempt = attempts.findByIdAndOrganizationIdForUpdate(attemptId, organizationId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!attempt.belongsTo(organizationId)) {
            throw new AttemptNotFoundException(attemptId);
        }
        if (!Objects.equals(studentId, attempt.getStudentId())) {
            throw new AttemptOwnershipException();
        }
        if (!Objects.equals(challengeId, attempt.getChallengeId())) {
            throw new AttemptNotFoundException(attemptId);
        }

        ChallengeType type = challenges.findById(attempt.getChallengeId())
                .orElseThrow(() -> new ChallengeNotFoundException(attempt.getChallengeId()))
                .getType();
        if (type == ChallengeType.PRACTICAL) {
            throw new PracticalDeliveryNotSupportedException();
        }
        throw new TheoreticalDeliveryNotSupportedException();
    }
}
