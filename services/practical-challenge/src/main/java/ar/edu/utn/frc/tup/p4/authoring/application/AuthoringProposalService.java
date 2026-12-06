package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Publishes and decides change set proposals. Accepting a proposal is a pure
 * review operation: it never calls {@code WorkspaceService.syncTemplate}, the
 * Git provider or any file write. Only the existing template save writes Git.
 */
@Service
@RequiredArgsConstructor
public class AuthoringProposalService {

    /** Decision that accepts selected changes. */
    private static final String ACCEPT = "ACCEPT";

    /** Decision that rejects the whole proposal. */
    private static final String REJECT = "REJECT";

    /** Proposals repository. */
    private final AuthoringProposalRepository proposals;

    /** Operations, for atomic READY publication. */
    private final AuthoringOperationRepository operations;

    /** Challenge repository, source of the locked current version. */
    private final PracticalChallengeJpaRepository challenges;

    /** Who may see and who may edit the challenge; copilot operations need edit. */
    private final ChallengeAccessPolicy challengeAccess;

    /** B2 change set parser and validator. */
    private final ChangeSetValidator validator;

    /** Configured proposal window. */
    private final AuthoringProperties properties;

    /** Time source. */
    private final Clock clock;

    /** Staged organization guard, checked before proposal expiry or decisions. */
    private final OrganizationAccess organizationAccess;

    /**
     * Reads a proposal, expiring it when due.
     * @param challengeId the challenge id
     * @param proposalId the proposal id
     * @param teacherId the professor id from the gateway
     * @return the proposal and its change set
     */
    @Transactional
    public AuthoringProposalView get(String challengeId, String proposalId, String teacherId) {
        AuthoringProposalEntity proposal = proposals.findById(proposalId)
                .orElseThrow(() -> organizationAccess.missingResource(notFound(proposalId)));
        PracticalChallengeEntity challenge = challenges.findById(proposal.getChallengeId())
                .orElseThrow(() -> organizationAccess.missingResource(
                        new PracticalChallengeNotFoundException(proposal.getChallengeId())));
        challengeAccess.requireEdit(challenge, teacherId);
        requireOwner(proposal, challengeId, teacherId);
        proposals.expireOneIfPending(proposalId, AuthoringProposalStatus.PENDING_REVIEW,
                AuthoringProposalStatus.EXPIRED, clock.instant());
        AuthoringProposalEntity current = proposals.findById(proposalId).orElseThrow(() -> notFound(proposalId));
        return new AuthoringProposalView(current, parse(current), null);
    }

    /**
     * Records the decision; never writes Git.
     * @param command the decision command
     * @return the decided proposal and the selected change set
     */
    @Transactional(noRollbackFor = AuthoringException.class)
    public AuthoringProposalView decide(AuthoringDecisionCommand command) {
        String challengeId = command.challengeId();
        String proposalId = command.proposalId();
        String teacherId = command.teacherId();
        String decision = command.decision();
        List<String> acceptedPaths = command.acceptedPaths();
        PracticalChallengeEntity challenge = challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> organizationAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
        challengeAccess.requireEdit(challenge, teacherId);
        AuthoringProposalEntity proposal = proposals.findByIdForUpdate(proposalId)
                .orElseThrow(() -> organizationAccess.missingResource(notFound(proposalId)));
        requireOwner(proposal, challengeId, teacherId);
        Instant now = clock.instant();
        requirePending(proposal, now);
        ChangeSet changeSet = parse(proposal);
        if (REJECT.equals(decision)) {
            requireEmptySelection(acceptedPaths);
            proposal.reject(now);
            proposals.save(proposal);
            return new AuthoringProposalView(proposal, new ChangeSet(changeSet.schemaVersion(),
                    changeSet.requestId(), changeSet.courseCohortId(), changeSet.challengeId(),
                    changeSet.baseRevision(), changeSet.snapshotSha256(), changeSet.summary(), List.of()),
                    List.of());
        }
        if (!ACCEPT.equals(decision)) {
            throw new AuthoringException(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.PRACTICAL_AUTHORING_REQUEST_INVALID,
                    "The decision must be ACCEPT or REJECT");
        }
        if (!Objects.equals(challenge.getVersionCommitSha(), proposal.getBaseRevision())) {
            proposal.markStale(now);
            proposals.save(proposal);
            throw new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_STALE_PROPOSAL,
                    "The challenge changed after the proposal was generated");
        }
        List<String> selected = selectPaths(changeSet, acceptedPaths);
        proposal.accept(now);
        proposals.save(proposal);
        List<ChangeSetOperation> accepted = changeSet.operations().stream()
                .filter(operation -> selected.contains(operation.path())).toList();
        return new AuthoringProposalView(proposal, new ChangeSet(changeSet.schemaVersion(),
                changeSet.requestId(), changeSet.courseCohortId(), changeSet.challengeId(),
                changeSet.baseRevision(), changeSet.snapshotSha256(), changeSet.summary(), accepted), selected);
    }

    /**
     * Publishes the change set and marks the operation READY.
     * Idempotent by operation.
     * @param operationId the operation id
     * @param changeSet the validated change set
     * @param pollToken the polling fence token
     * @return the proposal
     */
    @Transactional(noRollbackFor = AuthoringException.class)
    public AuthoringProposalEntity publish(String operationId, ChangeSet changeSet, String pollToken) {
        AuthoringOperationEntity operation = operations.findByIdForUpdate(operationId)
                .orElseThrow(() -> new AuthoringException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE,
                        "The authoring operation is no longer available"));
        var existing = proposals.findByOperationId(operationId);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (!Objects.equals(operation.getPollClaimToken(), pollToken)) {
            throw new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE,
                    "The authoring operation is no longer owned by this poller");
        }
        if (!operation.awaitsChangeSet()) {
            throw new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE,
                    "The authoring operation is not waiting for a change set");
        }
        Instant now = clock.instant();
        if (!now.isBefore(operation.getExpiresAt())) {
            operation.markExpired(now);
            operations.save(operation);
            throw new AuthoringException(HttpStatus.GONE,
                    PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_EXPIRED,
                    "The authoring operation expired before its change set arrived");
        }
        if (!operation.hasLivePollLease(now)) {
            throw new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE,
                    "The authoring polling lease expired before the change set was published");
        }
        String json = AuthoringWireJson.changeSetJson(changeSet);
        AuthoringProposalEntity proposal = AuthoringProposalEntity.builder()
                .id(UUID.randomUUID().toString())
                .operationId(operationId)
                .challengeId(operation.getChallengeId())
                .teacherId(operation.getTeacherId())
                .baseRevision(operation.getBaseRevision())
                .snapshotSha256(operation.getSnapshotSha256())
                .changeSet(json)
                .contentSha256(AuthoringWireJson.sha256(json))
                .status(AuthoringProposalStatus.PENDING_REVIEW)
                .createdAt(now)
                .updatedAt(now)
                .expiresAt(now.plus(properties.getProposalTtl()))
                .build();
        proposals.save(proposal);
        operation.markReady(now);
        operations.save(operation);
        return proposal;
    }

    private void requirePending(AuthoringProposalEntity proposal, Instant now) {
        if (proposal.getStatus() == AuthoringProposalStatus.PENDING_REVIEW
                && now.isBefore(proposal.getExpiresAt())) {
            return;
        }
        if (proposal.getStatus() == AuthoringProposalStatus.PENDING_REVIEW) {
            proposal.markExpired(now);
            proposals.save(proposal);
        }
        throw switch (proposal.getStatus()) {
            case EXPIRED -> new AuthoringException(HttpStatus.GONE,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROPOSAL_EXPIRED,
                    "The authoring proposal expired");
            case STALE -> new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_STALE_PROPOSAL,
                    "The challenge changed after the proposal was generated");
            default -> new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROPOSAL_DECIDED,
                    "The authoring proposal was already decided");
        };
    }

    private static List<String> selectPaths(ChangeSet changeSet, List<String> acceptedPaths) {
        if (acceptedPaths == null || acceptedPaths.isEmpty()
                || new HashSet<>(acceptedPaths).size() != acceptedPaths.size()) {
            throw new AuthoringException(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.PRACTICAL_AUTHORING_REQUEST_INVALID,
                    "ACCEPT requires a non-empty, unique accepted_paths list");
        }
        for (String path : acceptedPaths) {
            boolean known = changeSet.operations().stream()
                    .anyMatch(operation -> operation.path().equals(path));
            if (!known) {
                throw new AuthoringException(HttpStatus.UNPROCESSABLE_ENTITY,
                        PracticalErrorCode.PRACTICAL_AUTHORING_CHANGE_SET_INVALID,
                        "The accepted path is not part of the proposal");
            }
        }
        return List.copyOf(acceptedPaths);
    }

    private static void requireEmptySelection(List<String> acceptedPaths) {
        if (acceptedPaths != null && !acceptedPaths.isEmpty()) {
            throw new AuthoringException(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.PRACTICAL_AUTHORING_REQUEST_INVALID,
                    "REJECT requires an empty accepted_paths list");
        }
    }

    private ChangeSet parse(AuthoringProposalEntity proposal) {
        return validator.parse(proposal.getChangeSet());
    }

    private static void requireOwner(AuthoringProposalEntity proposal, String challengeId, String teacherId) {
        if (!Objects.equals(proposal.getChallengeId(), challengeId)) {
            throw notFound(proposal.getId());
        }
        if (!Objects.equals(proposal.getTeacherId(), teacherId)) {
            throw new AttemptOwnerMismatchException(
                    "The caller is not the owner of authoring proposal " + proposal.getId());
        }
    }

    private static AuthoringException notFound(String proposalId) {
        return new AuthoringException(HttpStatus.NOT_FOUND,
                PracticalErrorCode.PRACTICAL_AUTHORING_PROPOSAL_NOT_FOUND,
                "The authoring proposal " + proposalId + " does not exist");
    }
}
