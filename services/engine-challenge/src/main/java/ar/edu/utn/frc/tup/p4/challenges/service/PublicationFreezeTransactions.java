package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.model.DraftRevision;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.PracticalIdentity;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException.Reason;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengePublicationRevisionRepository;
import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The two short transactions of a publication freeze. Neither reaches the network: the peer call
 * happens between them, with no transaction and no lock held.
 *
 * <p>A draft is frozen once per definition digest before it is published. A published practical challenge is
 * frozen again whenever its Tema 05 content may have changed (tests, rubric, starter), which Motor's digest does
 * not cover: Tema 05 answers its newest revision, and the pin moves to it so new attempts open on it while the
 * attempts already opened keep the revision they pinned.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PublicationFreezeTransactions {

    /** States that own a draft digest; a draft keeps one such row per digest (V90, V152). */
    private static final Set<PublicationRevisionStatus> LIVE = EnumSet.of(PublicationRevisionStatus.FROZEN_PENDING,
            PublicationRevisionStatus.CONFIRMED, PublicationRevisionStatus.LEGACY_DRAFT);

    /** Challenge rows, locked for the duration of each short transaction. */
    private final ChallengeWriteLock locks;
    /** Draft versions. */
    private final AcademicVersions versions;
    /** Freeze journal. */
    private final ChallengePublicationRevisionRepository revisions;
    /** Application clock. */
    private final Clock clock;

    /** Phase one: records FROZEN_PENDING for the current draft, or replays what already exists.
     * An operation already journaled for the same challenge is replayed as it stands, and another
     * operation for a draft digest that already has a live row joins that row and its operation.
     * @param challengeId challenge being published
     * @param operationId idempotency key
     * @return journal row to continue with; its operation is the one to send to the peer
     */
    @Transactional
    public PublicationJournal begin(UUID challengeId, UUID operationId) {
        ChallengeEntity challenge = locks.acquire(challengeId)
                .orElseThrow(() -> new ChallengeNotFoundException(challengeId));
        ChallengePublicationRevisionEntity known = revisions.findByOperationId(operationId).orElse(null);
        if (known != null) {
            if (!challengeId.equals(known.getChallengeId())) {
                throw new PublicationFreezeConflictException(Reason.OPERATION_REUSED);
            }
            return PublicationJournal.of(known);
        }
        if (challenge.getType() != ChallengeType.PRACTICAL) {
            throw new PublicationFreezeConflictException(Reason.NOT_PRACTICAL);
        }
        if (challenge.getStatus() == ChallengeStatus.PUBLISHED) {
            return beginRevision(challenge, operationId);
        }
        if (challenge.getStatus() != ChallengeStatus.DRAFT) {
            throw new PublicationFreezeConflictException(Reason.NOT_DRAFT);
        }
        String digest = currentDigest(challenge);
        // Under the challenge lock, a pending, confirmed or legacy row for this digest is the operation in
        // flight or already settled for this draft: joining it means two operations never confirm one digest.
        PublicationJournal sameDraft = revisions
                .findByChallengeIdAndDraftRevisionAndStatusIn(challengeId, digest, LIVE).stream()
                .findFirst().map(PublicationJournal::of).orElse(null);
        if (sameDraft != null) {
            return sameDraft;
        }
        return newPending(challengeId, operationId, digest);
    }

    /**
     * Phase one for a published practical challenge: a new revision freeze. It never joins the confirmed
     * revision, whose content Tema 05 may have changed since; it joins only a freeze already in flight for the
     * same digest, so two concurrent editors ask Tema 05 once.
     * @param challenge locked published challenge
     * @param operationId idempotency key
     * @return the pending row to send to the peer
     */
    private PublicationJournal beginRevision(ChallengeEntity challenge, UUID operationId) {
        String digest = currentDigest(challenge);
        PublicationJournal inFlight = revisions
                .findByChallengeIdAndDraftRevisionAndStatusIn(challenge.getId(), digest,
                        EnumSet.of(PublicationRevisionStatus.FROZEN_PENDING))
                .stream().findFirst().map(PublicationJournal::of).orElse(null);
        return inFlight != null ? inFlight : newPending(challenge.getId(), operationId, digest);
    }

    private PublicationJournal newPending(UUID challengeId, UUID operationId, String digest) {
        try {
            return PublicationJournal.of(revisions.saveAndFlush(ChallengePublicationRevisionEntity.builder()
                    .id(UUID.randomUUID()).challengeId(challengeId).operationId(operationId)
                    .draftRevision(digest).status(PublicationRevisionStatus.FROZEN_PENDING)
                    .createdAt(LocalDateTime.now(clock)).build()));
        } catch (DataIntegrityViolationException lostRace) {
            throw new PublicationFreezeConflictException(Reason.OPERATION_REUSED, lostRace);
        }
    }

    /** Phase three: settles a pending row with the peer answer by compare-and-set.
     * It confirms only while the row is still pending and the draft still matches the frozen digest;
     * an unusable answer leaves the row pending, and a settled row is never rewritten.
     * @param rowId journal row opened by phase one
     * @param answer peer answer
     * @return row as it stands after settling
     */
    @Transactional
    public PublicationJournal settle(UUID rowId, FreezeAnswer answer) {
        UUID challengeId = revisions.findById(rowId).orElseThrow().getChallengeId();
        ChallengeEntity challenge = locks.acquire(challengeId)
                .orElseThrow(() -> new ChallengeNotFoundException(challengeId));
        ChallengePublicationRevisionEntity row = revisions.findById(rowId).orElseThrow();
        if (row.getStatus() == PublicationRevisionStatus.CONFIRMED) {
            requireSameIdentity(row, answer);
        } else if (row.getStatus() == PublicationRevisionStatus.FROZEN_PENDING) {
            if (challenge.getStatus() == ChallengeStatus.PUBLISHED) {
                ChallengePublicationRevisionEntity kept = settleRevision(row, challenge, answer);
                if (kept != null) {
                    return PublicationJournal.of(kept);
                }
            } else {
                settlePending(row, challenge, answer);
            }
        }
        return PublicationJournal.of(revisions.findById(rowId).orElseThrow());
    }

    /**
     * Phase three for a published practical challenge. A new Tema 05 revision is confirmed and becomes the
     * pinned publication, in this transaction; the same revision as the pinned one changes nothing and is
     * answered as the pinned row. A refusal, or a challenge without a Tema 05 publication, closes the row.
     * @param row pending revision freeze
     * @param challenge locked published challenge
     * @param answer peer answer
     * @return the pinned row when the content did not change, null when the row itself tells the outcome
     */
    private ChallengePublicationRevisionEntity settleRevision(ChallengePublicationRevisionEntity row,
            ChallengeEntity challenge, FreezeAnswer answer) {
        if (answer.outcome() == FreezeAnswer.Outcome.REJECTED || answer.outcome() == FreezeAnswer.Outcome.LEGACY) {
            revisions.closePending(row.getId(), PublicationRevisionStatus.REJECTED);
            return null;
        }
        if (!answer.confirmable()) {
            return null;
        }
        if (!row.getDraftRevision().equals(currentDigest(challenge))) {
            revisions.closePending(row.getId(), PublicationRevisionStatus.SUPERSEDED);
            return null;
        }
        ChallengePublicationRevisionEntity pinned = revisions.findByChallengeIdAndPublishedAtIsNotNull(
                challenge.getId()).orElse(null);
        if (pinned != null && sameRevision(pinned, answer)) {
            revisions.closePending(row.getId(), PublicationRevisionStatus.SUPERSEDED);
            return pinned;
        }
        ChallengePublicationRevisionEntity earlier = revisions.findByChallengeIdAndDraftRevisionAndStatusIn(
                challenge.getId(), row.getDraftRevision(), EnumSet.of(PublicationRevisionStatus.CONFIRMED))
                .stream().filter(confirmed -> sameRevision(confirmed, answer)).findFirst().orElse(null);
        if (earlier != null) {
            // Back to the content of an earlier revision: that confirmed row becomes the publication again.
            revisions.closePending(row.getId(), PublicationRevisionStatus.SUPERSEDED);
            if (pinned != null) {
                revisions.unpin(pinned.getId());
            }
            revisions.pin(earlier.getId(), LocalDateTime.now(clock));
            return revisions.findById(earlier.getId()).orElseThrow();
        }
        PracticalIdentity id = answer.identity();
        revisions.confirmPending(row.getId(), new ChallengePublicationRevisionRepository.Confirmation(
                answer.publicationId(), answer.revision(), id.mainSha(), id.testsSha(), id.ledgerVersionId(),
                id.compositionSha256(), id.evaluationSha256(), LocalDateTime.now(clock)));
        if (pinned != null) {
            revisions.unpin(pinned.getId());
        }
        revisions.pin(row.getId(), LocalDateTime.now(clock));
        return null;
    }

    private void settlePending(ChallengePublicationRevisionEntity row, ChallengeEntity challenge,
            FreezeAnswer answer) {
        boolean unchanged = challenge.getStatus() == ChallengeStatus.DRAFT
                && row.getDraftRevision().equals(currentDigest(challenge));
        if (answer.outcome() == FreezeAnswer.Outcome.REJECTED) {
            revisions.closePending(row.getId(), PublicationRevisionStatus.REJECTED);
        } else if (answer.outcome() == FreezeAnswer.Outcome.LEGACY) {
            // Tema 05 stored nothing, so a changed draft only needs a new operation.
            revisions.closePending(row.getId(), unchanged
                    ? PublicationRevisionStatus.LEGACY_DRAFT : PublicationRevisionStatus.REJECTED);
        } else if (answer.confirmable()) {
            if (unchanged) {
                PracticalIdentity id = answer.identity();
                revisions.confirmPending(row.getId(), new ChallengePublicationRevisionRepository.Confirmation(
                        answer.publicationId(), answer.revision(), id.mainSha(), id.testsSha(),
                        id.ledgerVersionId(), id.compositionSha256(), id.evaluationSha256(),
                        LocalDateTime.now(clock)));
            } else {
                revisions.closePending(row.getId(), PublicationRevisionStatus.SUPERSEDED);
            }
        }
    }

    private static boolean sameRevision(ChallengePublicationRevisionEntity row, FreezeAnswer answer) {
        return answer.publicationId().equals(row.getPublicationId())
                && answer.revision().equals(row.getPracticalRevision());
    }

    private static void requireSameIdentity(ChallengePublicationRevisionEntity row, FreezeAnswer answer) {
        if (!answer.confirmable()) {
            return;
        }
        PracticalIdentity id = answer.identity();
        boolean same = answer.publicationId().equals(row.getPublicationId())
                && answer.revision().equals(row.getPracticalRevision())
                && id.equals(new PracticalIdentity(row.getMainSha(), row.getTestsSha(), row.getLedgerVersionId(),
                        row.getCompositionSha256(), row.getEvaluationSha256()));
        if (!same) {
            throw new PublicationFreezeConflictException(Reason.IDENTITY_CONFLICT);
        }
    }

    private String currentDigest(ChallengeEntity challenge) {
        return DraftRevision.ofPractical(challenge.getId(), AcademicVersions.definition(versions.current(challenge)));
    }
}
