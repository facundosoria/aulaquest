package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Finds the current actionable proposal of a professor without a local id.
 * Expired pending rows are swept first, so only a live PENDING_REVIEW
 * proposal is returned.
 */
@Service
@RequiredArgsConstructor
public class AuthoringPendingProposalService {

    /** Proposals repository. */
    private final AuthoringProposalRepository proposals;

    /** Challenge repository, source of the challenge owner. */
    private final PracticalChallengeJpaRepository challenges;

    /** Who may see and who may edit the challenge; copilot operations need edit. */
    private final ChallengeAccessPolicy challengeAccess;

    /** B2 change set parser and validator. */
    private final ChangeSetValidator validator;

    /** Time source. */
    private final Clock clock;

    /** Staged organization guard, checked before expiring pending proposals. */
    private final OrganizationAccess organizationAccess;

    /**
     * Returns the current pending proposal of a professor and challenge.
     * @param challengeId the challenge id
     * @param teacherId the professor id from the gateway
     * @return the current pending proposal, or empty when there is none
     */
    @Transactional
    public Optional<AuthoringProposalView> findPending(String challengeId, String teacherId) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> organizationAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
        challengeAccess.requireEdit(challenge, teacherId);
        Instant now = clock.instant();
        proposals.expirePending(teacherId, challengeId, AuthoringProposalStatus.PENDING_REVIEW,
                AuthoringProposalStatus.EXPIRED, now);
        return proposals.findFirstByTeacherIdAndChallengeIdAndStatusAndExpiresAtAfterOrderByCreatedAtDescIdDesc(
                teacherId, challengeId, AuthoringProposalStatus.PENDING_REVIEW, now)
                .map(proposal -> new AuthoringProposalView(proposal,
                        validator.parse(proposal.getChangeSet()), null));
    }
}
