package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionCandidateEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.TemplateVersionRefKey;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionCandidateJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionChangeEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionChangeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRefEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRefJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRecoveryEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRecoveryJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.context.ApplicationEventPublisher;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Database-backed compare-and-swap coordinator shared by web authoring and the
 * teacher Git proxy. It owns the exclusive guard of a challenge, the durable
 * journal written before any upstream call, the immutable version map and the
 * compatibility read-model update.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class TemplateWriteCoordinatorService implements TemplateWriteCoordinator {

    /** Start of every refusal that names an operation id. */
    private static final String OPERATION_PREFIX = "The template operation ";

    /** Missing operation refusal shared by the write paths. */
    private static final String OPERATION_MISSING = "The template operation does not exist";

    /** Full ref name of the public template branch. */
    private static final String MAIN = "refs/heads/main";

    /** Full ref name of the hidden tests branch. */
    private static final String TESTS = "refs/heads/tests";

    /** Maximum stored idempotency key length. */
    private static final int OPERATION_ID_MAX = 128;

    /** Maximum stored failure code length. */
    private static final int FAILURE_CODE_MAX = 64;

    /** Failure code of a definitively rejected write. */
    private static final String UPSTREAM_REJECTED = "UPSTREAM_REJECTED";

    /** Failure code of a definitively partial write. */
    private static final String UPSTREAM_PARTIAL = "UPSTREAM_PARTIAL";

    /** Number of acquisition passes before an unresolved guard is refused. */
    private static final int ACQUIRE_ATTEMPTS = 3;

    /** Maximum stored quiescence reason length. */
    private static final int REASON_MAX = 1000;

    /** Maximum number of versions returned by one history read. */
    private static final int HISTORY_MAX = 100;

    /** Journal of pending and finalized operations. */
    private final ChallengeTemplateVersionJpaRepository versions;

    /** Immutable refs of baselines and finalized versions. */
    private final ChallengeTemplateVersionRefJpaRepository refs;

    /** Journaled changes of a pending operation. */
    private final ChallengeTemplateVersionChangeJpaRepository changes;

    /** Produced candidates of a pending web operation. */
    private final ChallengeTemplateVersionCandidateJpaRepository candidates;

    /** Operator quiescence evidence. */
    private final ChallengeTemplateVersionRecoveryJpaRepository recoveryEvidence;

    /** Challenge read-model source and target. */
    private final PracticalChallengeJpaRepository challenges;

    /** Short transactions of acquisition and finalization. */
    private final TransactionTemplate transactions;

    /** Guard and recovery configuration. */
    private final AuthoringGitProperties properties;

    /** Publishes the post-commit certification event. */
    private final ApplicationEventPublisher events;

    /** Time source of the leases and finalizations. */
    private Clock clock = Clock.systemUTC();

    /** Lazy bridge to reconciliation; set by Spring. */
    private TemplateWriteRecovery recovery;

    /**
     * Breaks the coordinator/recovery construction cycle. Recovery only calls
     * back into the public completion path, never into acquisition.
     * @param writeRecovery the recovery service
     */
    @Autowired
    @Lazy
    public void setRecovery(TemplateWriteRecovery writeRecovery) {
        this.recovery = writeRecovery;
    }

    /**
     * Replaces the clock in tests.
     * @param testClock the clock to use
     */
    void useClock(Clock testClock) {
        this.clock = testClock;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("PMD.EmptyCatchBlock") // A unique-index race is retried after reading the durable winner.
    public TemplateWriteLease acquire(String challengeId, String operationId, TemplateVersionSource source) {
        requireText(challengeId, "challengeId");
        requireText(operationId, "operationId");
        if (operationId.length() > OPERATION_ID_MAX) {
            throw new IllegalArgumentException("The operation id is too long");
        }
        if (source == null || source == TemplateVersionSource.BASELINE) {
            throw new IllegalArgumentException("Only an authored write can acquire the template guard");
        }
        for (int attempt = 0; attempt < ACQUIRE_ATTEMPTS; attempt++) {
            try {
                TemplateWriteLease acquired = transactions.execute(status -> tryAcquire(challengeId, operationId, source));
                if (acquired != null) {
                    return acquired;
                }
            } catch (DataIntegrityViolationException race) {
                // Another writer inserted first; inspect it on the next pass.
            }
            PendingState pending = transactions.execute(status -> inspect(challengeId, operationId));
            if (pending == null) {
                continue;
            }
            if (!pending.expired()) {
                throw new TemplateWriteBusyException(
                        "Another template write is in flight for challenge " + challengeId);
            }
            if (recovery == null) {
                throw new TemplateWriteRecoveryException(
                        "The expired template write of challenge " + challengeId + " cannot be reconciled");
            }
            recovery.reconcile(challengeId);
        }
        throw new TemplateWriteRecoveryException(
                "The pending template write of challenge " + challengeId
                        + " could not be reconciled safely; its upstream outcome is still unknown");
    }

    private TemplateWriteLease tryAcquire(String challengeId, String operationId, TemplateVersionSource source) {
        Instant now = clock.instant();
        // Every supported store (Postgres and the dev H2) serializes on the challenge
        // row, so the one-pending check is safe even where the partial unique index
        // of the production migration does not exist.
        challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        Optional<ChallengeTemplateVersionEntity> sameOperation =
                versions.findByChallengeIdAndOperationId(challengeId, operationId);
        if (sameOperation.isPresent()) {
            ChallengeTemplateVersionEntity existing = sameOperation.get();
            if (existing.getState() != TemplateVersionState.PENDING) {
                throw new TemplateWriteBusyException(
                        OPERATION_PREFIX + operationId + " already reached " + existing.getState());
            }
            if (isExpired(existing, now)) {
                return null;
            }
            throw new TemplateOperationInFlightException(
                    OPERATION_PREFIX + operationId + " is already in flight; repeat the same request shortly");
        }
        Optional<ChallengeTemplateVersionEntity> pending =
                versions.findFirstByChallengeIdAndState(challengeId, TemplateVersionState.PENDING);
        if (pending.isPresent()) {
            return isExpired(pending.get(), now) ? null : nullAfterThrowingBusy(challengeId);
        }
        UUID id = UUID.randomUUID();
        String token = UUID.randomUUID().toString();
        Instant expiresAt = now.plus(properties.getWriteLeaseTtl());
        ChallengeTemplateVersionEntity entity = ChallengeTemplateVersionEntity.builder()
                .id(id)
                .challengeId(challengeId)
                .source(source)
                .operationId(operationId)
                .state(TemplateVersionState.PENDING)
                .leaseToken(token)
                .leaseExpiresAt(expiresAt)
                .createdAt(now)
                .build();
        versions.saveAndFlush(entity);
        return new TemplateWriteLease(id, challengeId, operationId, token, expiresAt);
    }

    private TemplateWriteLease nullAfterThrowingBusy(String challengeId) {
        throw new TemplateWriteBusyException("Another template write is in flight for challenge " + challengeId);
    }

    private PendingState inspect(String challengeId, String operationId) {
        Optional<ChallengeTemplateVersionEntity> sameOperation =
                versions.findByChallengeIdAndOperationId(challengeId, operationId);
        if (sameOperation.isPresent()) {
            ChallengeTemplateVersionEntity existing = sameOperation.get();
            return new PendingState(existing.getState() == TemplateVersionState.PENDING,
                    isExpired(existing, clock.instant()));
        }
        return versions.findFirstByChallengeIdAndState(challengeId, TemplateVersionState.PENDING)
                .map(existing -> new PendingState(true, isExpired(existing, clock.instant())))
                .orElse(null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<TemplateOperationResult> replay(String challengeId, String operationId, String payloadHash) {
        Optional<ChallengeTemplateVersionEntity> stored = versions.findByChallengeIdAndOperationId(challengeId, operationId);
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        ChallengeTemplateVersionEntity version = stored.get();
        TemplateVersionState state = version.getState();
        if (state == TemplateVersionState.PENDING) {
            if (isExpired(version, clock.instant())) {
                return Optional.empty();
            }
            throw new TemplateOperationInFlightException(
                    OPERATION_PREFIX + operationId + " is still running; repeat the same request shortly");
        }
        if (state != TemplateVersionState.ACCEPTED && state != TemplateVersionState.PARTIAL) {
            return Optional.empty();
        }
        if (version.getPayloadHash() != null && payloadHash != null && !version.getPayloadHash().equals(payloadHash)) {
            throw new TemplateOperationPayloadMismatchException(OPERATION_PREFIX + operationId
                    + " already finished with a different request; use a new operation_id for a different save");
        }
        // The request was recorded but no commit: its first attempt answered an error after moving a branch
        // (PARTIAL or a later failure). Replaying a 200 would tell the editor the save is complete when it is not.
        // Rows written before V194 carry no payload hash and keep replaying from their stored refs.
        if (version.getPayloadHash() != null && version.getResultCommitSha() == null) {
            throw new TemplateOperationNotCompletedException(OPERATION_PREFIX + operationId
                    + " did not complete: part of the save reached the repository. Reload the template and save"
                    + " again with a new operation_id");
        }
        String sha = version.getResultCommitSha() != null ? version.getResultCommitSha()
                : refsOf(version.getId()).sha(MAIN).orElse(null);
        Instant committedAt = version.getResultCommittedAt() != null ? version.getResultCommittedAt()
                : version.getFinalizedAt();
        return Optional.of(new TemplateOperationResult(version.getPayloadHash(), sha, committedAt));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public TemplateWritePlan plan(TemplateWriteLease lease, TemplateWriteIntent intent) {
        ChallengeTemplateVersionEntity pending = lockLive(lease);
        if (pending.getState() != TemplateVersionState.PENDING) {
            throw new TemplateWriteBusyException("The template operation already finalized");
        }
        if (intent == null || intent.changes().isEmpty()) {
            throw new TemplateRefConflictException("A template write must journal at least one ref change");
        }
        validateIntent(intent);
        ChallengeTemplateVersionEntity baseline = baselineOf(pending.getChallengeId(), intent.observedRefs());
        pending.recordObservedBaseline(baseline.getId());
        versions.save(pending);
        persistChanges(pending.getId(), intent.changes());
        return new TemplateWritePlan(toVersion(baseline), expectedMap(intent));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public TemplateWriteLease renew(TemplateWriteLease lease) {
        ChallengeTemplateVersionEntity pending = lockLive(lease);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.getWriteLeaseTtl());
        pending.renewLease(expiresAt);
        versions.save(pending);
        return new TemplateWriteLease(lease.versionId(), lease.challengeId(), lease.operationId(),
                lease.token(), expiresAt);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public TemplateWriteLease recordCandidate(TemplateWriteLease lease, String refName, String candidateSha) {
        TemplateRef.requireBranchRef(refName);
        TemplateRef.requireCommitSha(candidateSha);
        ChallengeTemplateVersionEntity pending = lockLive(lease);
        List<ChallengeTemplateVersionChangeEntity> journal = changes.findByVersionIdOrderByRefNameAsc(pending.getId());
        boolean content = journal.stream().anyMatch(change -> change.getRefName().equals(refName)
                && change.getKind() == TemplateRefChangeKind.CONTENT);
        if (!content) {
            throw new TemplateRefConflictException("The ref " + refName + " is not a content change of this write");
        }
        Optional<ChallengeTemplateVersionCandidateEntity> existing = candidates.findById(
                new TemplateVersionRefKey(pending.getId(), TemplateRef.digest(refName)));
        if (existing.isPresent()) {
            if (!existing.get().getRefName().equals(refName)
                    || !existing.get().getCandidateSha().equals(candidateSha)) {
                throw new TemplateRefConflictException("The ref " + refName + " already recorded another candidate");
            }
            return lease;
        }
        candidates.saveAndFlush(ChallengeTemplateVersionCandidateEntity.builder()
                .versionId(pending.getId())
                .refName(refName)
                .candidateSha(candidateSha)
                .recordedAt(clock.instant())
                .build());
        return lease;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public TemplateVersion complete(TemplateWriteLease lease, TemplateWriteCompletion completion) {
        ChallengeTemplateVersionEntity version = versions.findByIdForUpdate(lease.versionId())
                .orElseThrow(() -> new TemplateWriteBusyException(OPERATION_MISSING));
        if (version.getState() != TemplateVersionState.PENDING) {
            return toVersion(version);
        }
        requireToken(version, lease);
        if (completion == null || completion.actualRefs() == null) {
            throw new TemplateRefConflictException("The actual upstream ref map is required");
        }
        TemplateRefMap observed = refsOf(version.getObservedVersionId());
        List<ChallengeTemplateVersionChangeEntity> journal = changes.findByVersionIdOrderByRefNameAsc(version.getId());
        Map<String, String> candidateShas = candidates.findByVersionIdOrderByRefNameAsc(version.getId()).stream()
                .collect(Collectors.toMap(ChallengeTemplateVersionCandidateEntity::getRefName,
                        ChallengeTemplateVersionCandidateEntity::getCandidateSha));
        Outcome outcome = classify(observed, completion.actualRefs(), journal, candidateShas);
        Instant now = clock.instant();
        if (outcome == Outcome.FAILED) {
            version.finalizeVersion(TemplateVersionState.FAILED, null, version.getObservedVersionId(),
                    UPSTREAM_REJECTED, now);
            return toVersion(versions.saveAndFlush(version));
        }
        if (completion.result() != null) {
            version.recordResult(completion.result().payloadHash(), completion.result().commitSha(),
                    completion.result().committedAt());
        }
        long sequence = nextSequence(version.getChallengeId());
        persistActualRefs(version.getId(), completion.actualRefs());
        version.finalizeVersion(outcome == Outcome.ACCEPTED ? TemplateVersionState.ACCEPTED : TemplateVersionState.PARTIAL,
                sequence, version.getObservedVersionId(),
                outcome == Outcome.ACCEPTED ? null : UPSTREAM_PARTIAL, now);
        versions.saveAndFlush(version);
        updateReadModel(version.getChallengeId(), completion.actualRefs(), completion.mainCertified(),
                completion.refactoringSourceChanged());
        events.publishEvent(new TemplateVersionFinalizedEvent(version.getChallengeId(),
                completion.actualRefs().sha(MAIN).orElse(null), completion.mainCertified(), version.getSource()));
        return toVersion(version);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public TemplateVersion fail(TemplateWriteLease lease, String failureCode) {
        ChallengeTemplateVersionEntity version = versions.findByIdForUpdate(lease.versionId())
                .orElseThrow(() -> new TemplateWriteBusyException(OPERATION_MISSING));
        if (version.getState() != TemplateVersionState.PENDING) {
            return toVersion(version);
        }
        requireToken(version, lease);
        String code = failureCode == null || failureCode.isBlank()
                ? UPSTREAM_REJECTED : truncate(failureCode, FAILURE_CODE_MAX);
        version.finalizeVersion(TemplateVersionState.FAILED, null, version.getObservedVersionId(), code,
                clock.instant());
        return toVersion(versions.saveAndFlush(version));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public TemplateVersion finalizeAfterQuiescence(TemplateWriteLease lease, TemplateWriteCompletion completion,
            String operatorId, String reason) {
        ChallengeTemplateVersionEntity version = versions.findByIdForUpdate(lease.versionId())
                .orElseThrow(() -> new TemplateWriteBusyException(OPERATION_MISSING));
        if (version.getState() != TemplateVersionState.PENDING) {
            return toVersion(version);
        }
        requireToken(version, lease);
        requireText(operatorId, "operatorId");
        requireText(reason, "reason");
        if (reason.length() > REASON_MAX) {
            throw new IllegalArgumentException("The quiescence reason is too long");
        }
        if (!recoveryEvidence.existsById(version.getId())) {
            recoveryEvidence.saveAndFlush(ChallengeTemplateVersionRecoveryEntity.builder()
                    .versionId(version.getId())
                    .operatorId(operatorId)
                    .reason(reason)
                    .recordedAt(clock.instant())
                    .build());
        }
        return complete(lease, completion);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<TemplateVersion> find(String challengeId, String operationId) {
        return versions.findByChallengeIdAndOperationId(challengeId, operationId).map(this::toVersion);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<TemplateVersion> history(String challengeId, int limit) {
        int bounded = Math.max(1, Math.min(limit, HISTORY_MAX));
        List<TemplateVersion> result = new ArrayList<>();
        for (ChallengeTemplateVersionEntity entity : versions
                .findByChallengeIdOrderBySequenceNumberDescCreatedAtDesc(challengeId, PageRequest.of(0, bounded))) {
            result.add(toVersion(entity));
        }
        return List.copyOf(result);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<TemplateVersion> latestAccepted(String challengeId) {
        return versions.findByChallengeIdAndStateInOrderBySequenceNumberDesc(challengeId,
                        List.of(TemplateVersionState.ACCEPTED, TemplateVersionState.PARTIAL), PageRequest.of(0, 1))
                .stream().findFirst().map(this::toVersion);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<TemplateVersion> recordProvisionedBaseline(String challengeId, TemplateRefMap observed) {
        requireText(challengeId, "challengeId");
        if (observed == null || observed.sha(MAIN).isEmpty()) {
            return Optional.empty();
        }
        return transactions.execute(status -> {
            // The challenge row serializes this against an acquisition, so a pending write is never overlapped.
            challenges.findByIdForReferenceUpdate(challengeId)
                    .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
            if (versions.findFirstByChallengeIdAndState(challengeId, TemplateVersionState.PENDING).isPresent()) {
                return Optional.empty();
            }
            Optional<TemplateVersion> existing = latestAccepted(challengeId);
            if (existing.isPresent()) {
                return existing;
            }
            return Optional.of(toVersion(baselineOf(challengeId, observed)));
        });
    }

    private ChallengeTemplateVersionEntity lockLive(TemplateWriteLease lease) {
        ChallengeTemplateVersionEntity pending = versions.findByIdForUpdate(lease.versionId())
                .orElseThrow(() -> new TemplateWriteBusyException(OPERATION_MISSING));
        if (pending.getState() != TemplateVersionState.PENDING) {
            throw new TemplateWriteBusyException("The template operation already finalized");
        }
        requireToken(pending, lease);
        if (isExpired(pending, clock.instant())) {
            throw new TemplateWriteBusyException(
                    "The template write guard expired; the operation must be reconciled, not extended");
        }
        return pending;
    }

    private static void requireToken(ChallengeTemplateVersionEntity version, TemplateWriteLease lease) {
        if (lease == null || lease.token() == null || !Objects.equals(version.getLeaseToken(), lease.token())) {
            throw new TemplateWriteBusyException("The template write guard belongs to another run");
        }
    }

    private void validateIntent(TemplateWriteIntent intent) {
        Map<String, String> required = intent.requiredObservedRefs();
        Map<String, TemplateRefChange> byRef = new LinkedHashMap<>();
        for (TemplateRefChange change : intent.changes()) {
            if (byRef.put(change.refName(), change) != null) {
                throw new TemplateRefConflictException("The write journals the ref " + change.refName() + " twice");
            }
            validateJournalBase(intent, required, change);
        }
        for (Map.Entry<String, String> entry : required.entrySet()) {
            String observedForRef = intent.observedRefs().shaOrZero(entry.getKey());
            String requiredSha = entry.getValue() == null ? TemplateRef.ZERO_SHA : entry.getValue();
            if (!Objects.equals(requiredSha, observedForRef)) {
                throw new TemplateRefConflictException("The observed base of " + entry.getKey() + " is stale");
            }
        }
    }

    private static void validateJournalBase(TemplateWriteIntent intent, Map<String, String> required,
            TemplateRefChange change) {
        if (!required.containsKey(change.refName())) {
            throw new TemplateRefConflictException(
                "Every touched ref must carry its observed old sha, including an absent one");
        }
        String observedForRef = intent.observedRefs().shaOrZero(change.refName());
        if (!Objects.equals(required.get(change.refName()), observedForRef)) {
            throw new TemplateRefConflictException("The observed base of " + change.refName() + " is stale");
        }
        String expectedOld = TemplateRef.isZero(change.expectedOldSha())
                ? TemplateRef.ZERO_SHA : change.expectedOldSha();
        if (!Objects.equals(expectedOld, observedForRef)) {
            throw new TemplateRefConflictException("The journaled base of " + change.refName() + " is stale");
        }
    }

    private ChallengeTemplateVersionEntity baselineOf(String challengeId, TemplateRefMap observed) {
        Optional<ChallengeTemplateVersionEntity> latest = versions
                .findByChallengeIdAndStateInOrderBySequenceNumberDesc(challengeId,
                        List.of(TemplateVersionState.ACCEPTED, TemplateVersionState.PARTIAL), PageRequest.of(0, 1))
                .stream().findFirst();
        if (latest.isPresent() && observed.sameAs(refsOf(latest.get().getId()))) {
            return latest.get();
        }
        Instant now = clock.instant();
        ChallengeTemplateVersionEntity baseline = ChallengeTemplateVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .sequenceNumber(nextSequence(challengeId))
                .source(TemplateVersionSource.BASELINE)
                .operationId("baseline:" + UUID.randomUUID())
                .state(TemplateVersionState.ACCEPTED)
                .createdAt(now)
                .finalizedAt(now)
                .sealed(false)
                .build();
        versions.saveAndFlush(baseline);
        persistActualRefs(baseline.getId(), observed);
        baseline.seal();
        versions.saveAndFlush(baseline);
        updateReadModel(challengeId, observed, false, true);
        return baseline;
    }

    private void persistChanges(UUID versionId, List<TemplateRefChange> journal) {
        List<ChallengeTemplateVersionChangeEntity> existing = changes.findByVersionIdOrderByRefNameAsc(versionId);
        if (!existing.isEmpty()) {
            return;
        }
        List<ChallengeTemplateVersionChangeEntity> rows = journal.stream()
                .map(change -> ChallengeTemplateVersionChangeEntity.builder()
                        .versionId(versionId)
                        .refKey(TemplateRef.digest(change.refName()))
                        .refName(change.refName())
                        .expectedOldSha(TemplateRef.isZero(change.expectedOldSha()) ? null : change.expectedOldSha())
                        .newSha(change.newSha())
                        .kind(change.kind())
                        .build())
                .toList();
        changes.saveAllAndFlush(rows);
    }

    private static TemplateRefMap expectedMap(TemplateWriteIntent intent) {
        TemplateRefMap expected = intent.observedRefs();
        for (TemplateRefChange change : intent.changes()) {
            if (change.newSha() != null) {
                expected = expected.with(change.refName(), change.newSha());
            } else if (change.kind() == TemplateRefChangeKind.DELETE) {
                expected = expected.without(change.refName());
            }
        }
        return expected;
    }

    private Outcome classify(TemplateRefMap observed, TemplateRefMap actual,
            List<ChallengeTemplateVersionChangeEntity> journal, Map<String, String> candidateShas) {
        boolean allApplied = true;
        boolean anyApplied = false;
        Set<String> touched = journal.stream().map(ChallengeTemplateVersionChangeEntity::getRefName)
                .collect(Collectors.toSet());
        for (ChallengeTemplateVersionChangeEntity change : journal) {
            boolean applied = applied(change, actual, candidateShas);
            allApplied &= applied;
            anyApplied |= applied;
        }
        boolean drift = driftOnUntouched(observed, actual, touched);
        if (allApplied && !drift) {
            return Outcome.ACCEPTED;
        }
        if (!anyApplied && actual.sameAs(observed)) {
            return Outcome.FAILED;
        }
        return Outcome.PARTIAL;
    }

    private static boolean applied(ChallengeTemplateVersionChangeEntity change, TemplateRefMap actual,
            Map<String, String> candidateShas) {
        String actualSha = actual.sha(change.getRefName()).orElse(null);
        return switch (change.getKind()) {
            case CREATE, UPDATE -> Objects.equals(actualSha, change.getNewSha());
            case DELETE -> actualSha == null;
            case CONTENT -> {
                String candidate = candidateShas.get(change.getRefName());
                yield candidate != null && Objects.equals(actualSha, candidate);
            }
        };
    }

    private static boolean driftOnUntouched(TemplateRefMap observed, TemplateRefMap actual, Set<String> touched) {
        for (Map.Entry<String, String> entry : observed.refs().entrySet()) {
            if (!touched.contains(entry.getKey())
                    && !Objects.equals(actual.sha(entry.getKey()).orElse(null), entry.getValue())) {
                return true;
            }
        }
        for (String ref : actual.refs().keySet()) {
            if (!touched.contains(ref) && !observed.contains(ref)) {
                return true;
            }
        }
        return false;
    }

    private void persistActualRefs(UUID versionId, TemplateRefMap actual) {
        List<ChallengeTemplateVersionRefEntity> rows = actual.refs().entrySet().stream()
                .map(entry -> ChallengeTemplateVersionRefEntity.builder()
                        .versionId(versionId)
                        .refKey(TemplateRef.digest(entry.getKey()))
                        .refName(entry.getKey())
                        .commitSha(entry.getValue())
                        .build())
                .toList();
        refs.saveAllAndFlush(rows);
    }

    private void updateReadModel(String challengeId, TemplateRefMap actual, boolean mainCertified,
            boolean refactoringSourceChanged) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        String main = actual.sha(MAIN).orElse(null);
        String tests = actual.sha(TESTS).orElse(null);
        boolean mainChanged = !Objects.equals(challenge.getVersionCommitSha(), main);
        String sanitized = mainCertified ? main
                : mainChanged ? null : challenge.getSanitizedTemplateCommitSha();
        challenges.recordTemplateVersionReadModel(challengeId, main, tests, sanitized,
                mainChanged && refactoringSourceChanged);
    }

    private long nextSequence(String challengeId) {
        Long max = versions.maxSequence(challengeId);
        return max == null ? 1L : max + 1L;
    }

    private TemplateRefMap refsOf(UUID versionId) {
        if (versionId == null) {
            return TemplateRefMap.empty();
        }
        Map<String, String> map = new LinkedHashMap<>();
        refs.findByVersionIdOrderByRefNameAsc(versionId)
                .forEach(ref -> map.put(ref.getRefName(), ref.getCommitSha()));
        return new TemplateRefMap(map);
    }

    private TemplateVersion toVersion(ChallengeTemplateVersionEntity version) {
        TemplateRefMap map = version.getState() == TemplateVersionState.ACCEPTED
                || version.getState() == TemplateVersionState.PARTIAL
                ? refsOf(version.getId()) : TemplateRefMap.empty();
        return new TemplateVersion(version.getId(), version.getChallengeId(),
                version.getSequenceNumber() == null ? 0L : version.getSequenceNumber(),
                version.getSource(), version.getOperationId(), version.getState(), map,
                version.getCreatedAt(), version.getFinalizedAt(), version.getFailureCode());
    }

    private boolean isExpired(ChallengeTemplateVersionEntity version, Instant now) {
        return version.getLeaseExpiresAt() == null || !version.getLeaseExpiresAt().isAfter(now);
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("The " + name + " is required");
        }
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** Classification of one definitive completion. */
    private enum Outcome {

        /** Every journaled change applied with no drift. */
        ACCEPTED,

        /** Only some journaled changes applied, or untouched refs drifted. */
        PARTIAL,

        /** No journaled change applied. */
        FAILED
    }

    /**
     * Observed pending state used by acquisition.
     * @param pending whether a pending row exists
     * @param expired whether its lease expired
     */
    private record PendingState(boolean pending, boolean expired) {
    }
}
