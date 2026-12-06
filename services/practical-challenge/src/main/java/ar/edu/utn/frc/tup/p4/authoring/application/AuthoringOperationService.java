package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.WorkspaceSnapshot;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.authoring.application.port.out.CourseAuthoringPolicyPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.persistence.EntityManager;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Starts and reads the professor authoring operation. The remote course policy
 * is confirmed outside the durable transaction and the challenge lock; the
 * locked creation revalidates the owner, the persisted cohort and the
 * idempotency, builds the snapshot before the local row is written, and only
 * dispatches the LLM after the transaction commits.
 */
@Service
@RequiredArgsConstructor
public class AuthoringOperationService {

    /** Safe detail when Cursos cannot confirm the gate. */
    private static final String PROPERTY_UNAVAILABLE = "The course authoring policy cannot be confirmed";

    /** States that count against the active-operation limit. */
    private static final Set<AuthoringOperationStatus> ACTIVE = Set.of(
            AuthoringOperationStatus.PENDING_DISPATCH,
            AuthoringOperationStatus.ACCEPTED,
            AuthoringOperationStatus.GENERATING);

    /** Challenge repository, source of the persisted cohort and lock. */
    private final PracticalChallengeJpaRepository challenges;

    /** Who may see and who may edit the challenge; copilot operations need edit. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Durable operations. */
    private final AuthoringOperationRepository operations;

    /** Proposals, only read here to report their id. */
    private final AuthoringProposalRepository proposals;

    /** Fail-closed gate of Cursos. */
    private final CourseAuthoringPolicyPort coursePolicy;

    /** Snapshot builder. */
    private final WorkspaceSnapshotService snapshots;

    /** Dispatcher of the persisted operation. */
    private final AuthoringOperationDispatcher dispatcher;

    /** Correlation captured when the operation is created. */
    private final KafkaCorrelationContext correlationContext;

    /** Configured limits. */
    private final AuthoringProperties properties;

    /** Time source. */
    private final Clock clock;

    /** Transaction manager of the locked creation. */
    private final PlatformTransactionManager transactionManager;

    /** Drops a stale first-level entity before the locked revalidation. */
    private final EntityManager entityManager;

    /** Staged organization guard for creation, replays and auxiliary reads. */
    private final OrganizationAccess organizationAccess;

    /**
     * Starts an operation or replays an identical idempotent request. The
     * remote policy is confirmed outside any durable transaction or challenge
     * lock; the locked creation refreshes the challenge and revalidates the
     * owner, the persisted cohort and the idempotency before writing.
     * @param command the start command
     * @return the operation and whether it was a replay
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AuthoringOperationView start(AuthoringStartCommand command) {
        String challengeId = command.challengeId();
        String teacherId = command.teacherId();
        String idempotencyKey = command.idempotencyKey();
        String instruction = command.instruction();
        String clientBaseRevision = command.clientBaseRevision();
        command.requireRequest();
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> organizationAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
        requireEditor(challenge, teacherId);
        String cohortId = requireCohort(challenge);
        WorkspaceSnapshot draftSnapshot = AuthoringDraftSnapshotSupport.draftSnapshot(snapshots, command, challenge);
        String payloadSha256 = AuthoringDraftSnapshotSupport.payloadSha256(challengeId, instruction,
                clientBaseRevision, draftSnapshot == null ? null : draftSnapshot.sha256());
        var existing = operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(
                teacherId, challengeId, idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), payloadSha256);
        }
        coursePolicy.requireAuthoringEnabled(cohortId);
        return new TransactionTemplate(transactionManager).execute(status ->
                createLocked(command, cohortId, payloadSha256, draftSnapshot));
    }

    private AuthoringOperationView createLocked(AuthoringStartCommand command, String expectedCohortId,
            String payloadSha256, WorkspaceSnapshot draftSnapshot) {
        String challengeId = command.challengeId();
        String teacherId = command.teacherId();
        PracticalChallengeEntity challenge = challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> organizationAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
        entityManager.refresh(challenge);
        requireEditor(challenge, teacherId);
        if (!Objects.equals(requireCohort(challenge), expectedCohortId)) {
            throw policyUnavailable();
        }
        var existing = operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(
                teacherId, challengeId, command.idempotencyKey());
        if (existing.isPresent()) {
            return replay(existing.get(), payloadSha256);
        }
        Instant now = clock.instant();
        expireRows(teacherId, challengeId, now);
        requireActiveLimit(teacherId, challengeId);
        requirePendingProposalLimit(teacherId, challengeId);
        String baseRevision = AuthoringDraftSnapshotSupport.requireBaseRevision(challenge);
        AuthoringDraftSnapshotSupport.requireDraftBaseRevision(draftSnapshot, baseRevision);
        if (properties.isRequireBaseRevision() && command.clientBaseRevision() != null
                && !command.clientBaseRevision().isBlank()
                && !command.clientBaseRevision().equals(baseRevision)) {
            throw AuthoringDraftSnapshotSupport.staleProposal();
        }
        WorkspaceSnapshot snapshot = draftSnapshot != null
                ? draftSnapshot : snapshots.snapshotFor(challenge, teacherId);
        KafkaCorrelationContext.Correlation correlation = correlationContext.current();
        AuthoringOperationEntity operation = AuthoringOperationEntity.builder()
                .id(UUID.randomUUID().toString())
                .challengeId(challengeId)
                .teacherId(teacherId)
                .courseCohortId(expectedCohortId)
                .idempotencyKey(command.idempotencyKey())
                .payloadSha256(payloadSha256)
                .baseRevision(baseRevision)
                .snapshotSha256(snapshot.sha256())
                .instruction(command.instruction())
                .snapshot(snapshot.manifestJson())
                .status(AuthoringOperationStatus.PENDING_DISPATCH)
                .dispatchAttempts(0)
                .nextDispatchAt(now)
                .expiresAt(now.plus(properties.getOperationTtl()))
                .requestId(correlation.requestId())
                .traceparent(correlation.traceparent())
                .createdAt(now)
                .updatedAt(now)
                .build();
        operations.save(operation);
        dispatcher.submitAfterCommit(operation.getId());
        return view(operation, false);
    }

    private AuthoringOperationView replay(AuthoringOperationEntity operation, String payloadSha256) {
        if (!Objects.equals(operation.getPayloadSha256(), payloadSha256)) {
            throw new AuthoringException(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.PRACTICAL_AUTHORING_IDEMPOTENCY_REUSED,
                    "The idempotency key was already used with a different payload");
        }
        return view(operation, true);
    }

    private static String requireCohort(PracticalChallengeEntity challenge) {
        String cohortId = challenge.getCourseCohortId();
        if (cohortId == null || cohortId.isBlank()) {
            throw policyUnavailable();
        }
        return cohortId;
    }

    private static AuthoringException policyUnavailable() {
        return new AuthoringException(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE, PROPERTY_UNAVAILABLE);
    }

    /**
     * Reads an operation, expiring it when due.
     * @param challengeId the challenge id
     * @param operationId the operation id
     * @param teacherId the professor id from the gateway
     * @return the operation
     */
    @Transactional
    public AuthoringOperationView get(String challengeId, String operationId, String teacherId) {
        AuthoringOperationEntity operation = operations.findById(operationId)
                .orElseThrow(() -> organizationAccess.missingResource(notFound(operationId)));
        PracticalChallengeEntity challenge = challenges.findById(operation.getChallengeId())
                .orElseThrow(() -> organizationAccess.missingResource(
                        new PracticalChallengeNotFoundException(operation.getChallengeId())));
        requireEditor(challenge, teacherId);
        requireOwner(operation, challengeId, teacherId);
        expireRows(teacherId, challengeId, clock.instant());
        AuthoringOperationEntity current = operations.findById(operationId).orElseThrow(
                () -> notFound(operationId));
        return view(current, false);
    }

    /**
     * Adds the proposal id of an operation, when it exists.
     * @param operationId the operation id
     * @return the proposal id or null
     */
    public String proposalIdOf(String operationId) {
        return proposals.findByOperationId(operationId).map(proposal -> proposal.getId()).orElse(null);
    }

    private AuthoringOperationView view(AuthoringOperationEntity operation, boolean replay) {
        String proposalId = proposals.findByOperationId(operation.getId())
                .map(proposal -> proposal.getId()).orElse(null);
        return new AuthoringOperationView(operation, proposalId, replay);
    }

    private void expireRows(String teacherId, String challengeId, Instant now) {
        operations.expireActive(teacherId, challengeId, ACTIVE, AuthoringOperationStatus.EXPIRED, now);
        proposals.expirePending(teacherId, challengeId, AuthoringProposalStatus.PENDING_REVIEW,
                AuthoringProposalStatus.EXPIRED, now);
    }

    private void requireActiveLimit(String teacherId, String challengeId) {
        long active = operations.countByTeacherIdAndChallengeIdAndStatusIn(teacherId, challengeId, ACTIVE);
        if (active >= properties.getMaxActiveOperationsPerTeacherChallenge()) {
            throw new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_ACTIVE,
                    "Another authoring operation is already active for this challenge");
        }
    }

    private void requirePendingProposalLimit(String teacherId, String challengeId) {
        long pending = proposals.countByTeacherIdAndChallengeIdAndStatus(teacherId, challengeId,
                AuthoringProposalStatus.PENDING_REVIEW);
        if (pending >= properties.getMaxPendingProposalsPerTeacherChallenge()) {
            throw new AuthoringException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROPOSAL_PENDING,
                    "A proposal is already pending review for this challenge");
        }
    }

    /**
     * Requires the caller to edit the challenge: copilot operations change its
     * content.
     * @param challenge the challenge
     * @param teacherId the caller
     */
    private void requireEditor(PracticalChallengeEntity challenge, String teacherId) {
        challengeAccess.requireEdit(challenge, teacherId);
    }

    private static void requireOwner(AuthoringOperationEntity operation, String challengeId, String teacherId) {
        if (!Objects.equals(operation.getChallengeId(), challengeId)) {
            throw notFound(operation.getId());
        }
        if (!Objects.equals(operation.getTeacherId(), teacherId)) {
            throw new AttemptOwnerMismatchException(
                    "The caller is not the owner of authoring operation " + operation.getId());
        }
    }

    private static AuthoringException notFound(String operationId) {
        return new AuthoringException(HttpStatus.NOT_FOUND,
                PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_NOT_FOUND,
                "The authoring operation " + operationId + " does not exist");
    }

}
