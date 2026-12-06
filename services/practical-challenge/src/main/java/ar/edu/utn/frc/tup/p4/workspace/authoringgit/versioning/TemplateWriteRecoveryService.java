package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionCandidateEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionCandidateJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionChangeEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionChangeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRefEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRefJpaRepository;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Bounded reconciliation of expired pending template writes.
 *
 * <p>Expiry alone proves nothing: a writer may be paused between its probe and
 * its upstream request. This service only finalizes an operation when the full
 * upstream map proves that every journaled candidate it recorded was applied.
 * Any other pending row stays pending and keeps blocking new writes; an
 * operator must first prove the old writer and upstream are quiescent, then run
 * the documented reconciliation procedure. No write is ever replayed here.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TemplateWriteRecoveryService implements TemplateWriteRecovery {

    /** Recovery logger; it never logs a credential or file content. */
    private static final Logger LOG = LoggerFactory.getLogger(TemplateWriteRecoveryService.class);

    /** Journal of pending and finalized operations. */
    private final ChallengeTemplateVersionJpaRepository versions;

    /** Immutable refs of the observed baseline and finalized versions. */
    private final ChallengeTemplateVersionRefJpaRepository refs;

    /** Journaled changes of a pending operation. */
    private final ChallengeTemplateVersionChangeJpaRepository changes;

    /** Produced candidates of a pending web operation. */
    private final ChallengeTemplateVersionCandidateJpaRepository candidates;

    /** Authoritative full upstream branch map. */
    private final TemplateRefReader refReader;

    /** Finalizes a reconciled operation through the shared coordinator. */
    private final TemplateWriteCoordinator coordinator;

    /** Guard and recovery configuration. */
    private final AuthoringGitProperties properties;

    /** Time source of the sweep and lease checks. */
    private Clock clock = Clock.systemUTC();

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
    @Scheduled(fixedDelayString = "${app.authoring.git.recovery-interval-ms:60000}",
            initialDelayString = "${app.authoring.git.recovery-interval-ms:60000}")
    public void reconcileExpired() {
        List<ChallengeTemplateVersionEntity> expired = versions
                .findByStateAndLeaseExpiresAtBeforeOrderByLeaseExpiresAtAsc(TemplateVersionState.PENDING,
                        clock.instant(), org.springframework.data.domain.PageRequest.of(0,
                                Math.max(1, properties.getRecoveryBatchSize())));
        for (ChallengeTemplateVersionEntity pending : expired) {
            try {
                reconcile(pending.getChallengeId());
            } catch (RuntimeException failure) {
                LOG.warn("The pending template write of challenge {} could not be reconciled: {}",
                        pending.getChallengeId(), failure.getMessage());
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void reconcile(String challengeId) {
        Optional<ChallengeTemplateVersionEntity> found = pendingOf(challengeId);
        if (found.isEmpty()) {
            return;
        }
        ChallengeTemplateVersionEntity pending = found.get();
        if (pending.getLeaseExpiresAt() != null && pending.getLeaseExpiresAt().isAfter(clock.instant())) {
            return;
        }
        TemplateRefMap actual = refReader.readBranchRefs(challengeId);
        List<ChallengeTemplateVersionChangeEntity> journal = changesOf(pending.getId());
        Map<String, String> candidateShas = candidateShasOf(pending.getId());
        if (!fullCandidateMapObserved(pending, journal, candidateShas, actual)) {
            LOG.info("The pending template write of challenge {} stays pending: its candidate map is not "
                    + "fully observed upstream and quiescence is not proven", challengeId);
            return;
        }
        TemplateWriteLease lease = new TemplateWriteLease(pending.getId(), challengeId, pending.getOperationId(),
                pending.getLeaseToken(), pending.getLeaseExpiresAt());
        coordinator.complete(lease, new TemplateWriteCompletion(actual, false));
        LOG.info("The pending template write {} of challenge {} was reconciled from its candidate map",
                pending.getId(), challengeId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void reconcileAfterQuiescence(String challengeId, String operationId, String operatorId,
            String reason) {
        Optional<ChallengeTemplateVersionEntity> found =
                versions.findByChallengeIdAndOperationId(challengeId, operationId);
        if (found.isEmpty() || found.get().getState() != TemplateVersionState.PENDING) {
            return;
        }
        ChallengeTemplateVersionEntity pending = found.get();
        TemplateRefMap actual = refReader.readBranchRefs(challengeId);
        TemplateWriteLease lease = new TemplateWriteLease(pending.getId(), challengeId, pending.getOperationId(),
                pending.getLeaseToken(), pending.getLeaseExpiresAt());
        coordinator.finalizeAfterQuiescence(lease, new TemplateWriteCompletion(actual, false), operatorId, reason);
        LOG.warn("The pending template write {} of challenge {} was reconciled after operator {} proved "
                + "quiescence", pending.getId(), challengeId, operatorId);
    }

    private Optional<ChallengeTemplateVersionEntity> pendingOf(String challengeId) {
        return versions.findFirstByChallengeIdAndState(challengeId, TemplateVersionState.PENDING);
    }

    private List<ChallengeTemplateVersionChangeEntity> changesOf(java.util.UUID versionId) {
        return changes.findByVersionIdOrderByRefNameAsc(versionId);
    }

    private Map<String, String> candidateShasOf(java.util.UUID versionId) {
        Map<String, String> map = new LinkedHashMap<>();
        for (ChallengeTemplateVersionCandidateEntity candidate
                : candidates.findByVersionIdOrderByRefNameAsc(versionId)) {
            map.put(candidate.getRefName(), candidate.getCandidateSha());
        }
        return map;
    }

    private boolean fullCandidateMapObserved(ChallengeTemplateVersionEntity pending,
            List<ChallengeTemplateVersionChangeEntity> journal, Map<String, String> candidateShas,
            TemplateRefMap actual) {
        if (journal.isEmpty()) {
            return false;
        }
        TemplateRefMap expected = observedOf(pending);
        for (ChallengeTemplateVersionChangeEntity change : journal) {
            if (change.getKind() == TemplateRefChangeKind.DELETE) {
                expected = expected.without(change.getRefName());
            } else if (change.getKind() == TemplateRefChangeKind.CONTENT) {
                String candidate = candidateShas.get(change.getRefName());
                if (candidate == null) {
                    return false;
                }
                expected = expected.with(change.getRefName(), candidate);
            } else {
                expected = expected.with(change.getRefName(), change.getNewSha());
            }
        }
        return actual.sameAs(expected);
    }

    private TemplateRefMap observedOf(ChallengeTemplateVersionEntity pending) {
        Map<String, String> map = new LinkedHashMap<>();
        if (pending.getObservedVersionId() != null) {
            for (ChallengeTemplateVersionRefEntity ref
                    : refs.findByVersionIdOrderByRefNameAsc(pending.getObservedVersionId())) {
                map.put(ref.getRefName(), ref.getCommitSha());
            }
        }
        return new TemplateRefMap(map);
    }
}
