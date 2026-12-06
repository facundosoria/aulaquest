package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.GradingPlanModeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidStateTransitionException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The locking transactions of a challenge lifecycle transition. The grading-plan guard runs
 * before these methods, so that peer call never holds a row lock; content confirmation still
 * runs under the lock because it decides the same state change.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class ChallengePublicationTransactions {
    /** Automatic publication after content confirmation. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengePublicationTransactions.class);

    /** Stable identity persistence. */
    private final ChallengeRepository challenges;
    /** Academic snapshots. */
    private final AcademicVersions versions;
    /** Authoritative content confirmation. */
    private final ContentConfirmation content;
    /** Ownership lookup. */
    private final ChallengeAccess access;
    /** Transactional outbox for archival events. */
    private final ChallengeArchivedOutbox archivedOutbox;
    /** Transactional outbox for publication events. */
    private final ChallengePublishedOutbox publishedOutbox;
    /** Tema 04's authoritative archival precondition. */
    private final GatewayTheoreticalChallengeClient theoretical;
    /** Practical publication freeze check; inert while disabled. */
    private final PublicationRevisionGate publicationRevision;
    /** Application clock that decides whether a new deadline is still ahead. */
    private final Clock clock;

    /** Publishes or archives under the challenge lock.
     * @param id challenge identity
     * @param next requested status
     * @param keepSchedule whether the request keeps the scheduled date
     * @param editor authenticated editor
     * @param gradingPlanActive whether Tema 05 reported an active plan before the lock
     * @return resulting challenge
     */
    @Transactional
    public ChallengeResponse status(UUID id, ChallengeStatus next, boolean keepSchedule, CurrentUser editor,
            boolean gradingPlanActive) {
        ChallengeEntity challenge = access.writableForUpdate(id, editor);
        ChallengeStatus previousStatus = challenge.getStatus();
        if (previousStatus == ChallengeStatus.PUBLISHED && next == ChallengeStatus.PUBLISHED) {
            return republish(challenge, versions.current(challenge), keepSchedule, LocalDateTime.now(clock));
        }
        if (!challenge.getStatus().canTransitionTo(next)) {
            throw new InvalidStateTransitionException(challenge.getStatus(), next);
        }
        if (next == ChallengeStatus.ARCHIVED && challenge.getType() == ChallengeType.THEORETICAL) {
            theoretical.checkDeactivation(id, challenge.getOrganizationId());
        }
        ChallengeVersionEntity version = versions.current(challenge);
        LocalDateTime now = LocalDateTime.now(clock);
        if (next == ChallengeStatus.PUBLISHED) {
            applyPublished(challenge, version, keepSchedule, now, gradingPlanActive);
        }
        challenge.setStatus(next);
        challenge.setUpdatedAt(now);
        if (next == ChallengeStatus.PUBLISHED && previousStatus == ChallengeStatus.DRAFT) {
            publishedOutbox.recordChallengePublished(challenge, editor != null ? editor.id() : null);
        }
        if (next == ChallengeStatus.ARCHIVED) {
            challenge.setArchivedAt(now);
            archivedOutbox.recordOnArchive(challenge, previousStatus, editor);
        }
        challenges.save(challenge);
        return ChallengeViews.challenge(challenge, version);
    }

    /** Publishes a draft whose content is already available, whatever its opening date.
     * The content lookup runs inside the locking transaction; the grading-plan guard already
     * ran before it. A draft that is not ready is scheduled for another try at {@code retryAt}.
     * @param id challenge identity
     * @param retryAt earliest instant for the next try when the draft is not ready
     * @param gradingPlanActive whether Tema 05 reported an active plan before the lock
     * @return true when the challenge was published, false when it stays a draft
     */
    @Transactional
    public boolean publishDue(UUID id, LocalDateTime retryAt, boolean gradingPlanActive) {
        ChallengeEntity challenge = access.findForUpdateIfPresent(id).orElse(null);
        if (challenge == null || challenge.getStatus() != ChallengeStatus.DRAFT || !challenge.isAutoPublish()) {
            return false;
        }
        if (!isPublishable(challenge, gradingPlanActive)) {
            challenge.setOpeningRetryAt(retryAt);
            challenges.save(challenge);
            return false;
        }
        challenge.setStatus(ChallengeStatus.PUBLISHED);
        challenge.setOpeningRetryAt(null);
        challenge.setUpdatedAt(LocalDateTime.now());
        challenges.save(challenge);
        publishedOutbox.recordChallengePublished(challenge, null);
        LOGGER.info("CHALLENGE_AUTO_PUBLISHED_BY_RECONCILIATION challengeId={}", id);
        return true;
    }

    /** Publishes a draft whose first content was just confirmed, even before its opening date.
     * A draft created with {@code auto_publish = false} waits for its author.
     * @param id challenge identity
     * @param gradingPlanActive whether Tema 05 reported an active plan before the lock
     * @return true when the challenge was published
     */
    @Transactional
    public boolean publishConfirmedDraft(UUID id, boolean gradingPlanActive) {
        ChallengeEntity challenge = access.findForUpdateIfPresent(id).orElse(null);
        if (challenge == null || challenge.getStatus() != ChallengeStatus.DRAFT || !challenge.isAutoPublish()
                || !isPublishable(challenge, gradingPlanActive)) {
            return false;
        }
        challenge.setStatus(ChallengeStatus.PUBLISHED);
        challenge.setOpeningRetryAt(null);
        challenge.setUpdatedAt(LocalDateTime.now());
        challenges.save(challenge);
        publishedOutbox.recordChallengePublished(challenge, null);
        LOGGER.info("CHALLENGE_AUTO_PUBLISHED challengeId={}", id);
        return true;
    }

    /** Publishes the draft reserved by a copy-to-cohort operation.
     * The requester was authorized before the destination existed, so this path does
     * not ask Courses again; it still requires the confirmed content and the complete
     * definition before publishing, and records the same publication event.
     * @param id destination challenge, still a draft
     * @param editor requester of the copy, recorded as the publishing actor
     */
    @Transactional
    public void publishCopiedDraft(UUID id, UUID editor) {
        ChallengeEntity challenge = access.findForUpdateIfPresent(id)
                .orElseThrow(() -> new ChallengeNotFoundException(id));
        if (challenge.getStatus() != ChallengeStatus.DRAFT) {
            return;
        }
        ChallengeVersionEntity version = versions.current(challenge);
        requirePublishable(challenge, version, false);
        challenge.setStatus(ChallengeStatus.PUBLISHED);
        challenge.setOpeningRetryAt(null);
        challenge.setUpdatedAt(LocalDateTime.now(clock));
        challenges.save(challenge);
        publishedOutbox.recordChallengePublished(challenge, editor);
        LOGGER.info("CHALLENGE_COPY_PUBLISHED challengeId={}", id);
    }

    /** Defers a failed publication only after its transaction has rolled back.
     * @param id challenge identity
     * @param retryAt next eligible reconciliation time
     */
    @Transactional
    public void deferPublication(UUID id, LocalDateTime retryAt) {
        access.findForUpdateIfPresent(id).filter(row -> row.getStatus() == ChallengeStatus.DRAFT)
                .ifPresent(row -> {
                    row.setOpeningRetryAt(retryAt);
                    challenges.save(row);
                });
    }

    private void applyPublished(ChallengeEntity challenge, ChallengeVersionEntity version, boolean keepSchedule,
            LocalDateTime now, boolean gradingPlanActive) {
        requirePublishable(challenge, version, gradingPlanActive);
        applyOpening(challenge, keepSchedule, now);
    }

    /**
     * Applies the requested opening date: SCHEDULED requires a future date and NOW opens it right away.
     *
     * @param challenge challenge being opened
     * @param keepSchedule whether the request keeps the scheduled date
     * @param now current instant
     * @return whether the opening date changed
     */
    private static boolean applyOpening(ChallengeEntity challenge, boolean keepSchedule, LocalDateTime now) {
        boolean scheduled = challenge.getOpensAt() != null && challenge.getOpensAt().isAfter(now);
        if (keepSchedule && !scheduled) {
            throw ValidationException.requires("opening SCHEDULED requires a future opens_at", "opening", null,
                    "opens_at");
        }
        if (scheduled && !keepSchedule) {
            challenge.setOpensAt(now);
            return true;
        }
        return false;
    }

    /**
     * Answers a repeated publish. A plain repeat changes nothing and emits no events; an explicit
     * opening request is applied the same way the first publication would apply it.
     *
     * @param challenge already published challenge, locked
     * @param version current version
     * @param keepSchedule whether the request keeps the scheduled date
     * @param now current instant
     * @return resulting challenge
     */
    private ChallengeResponse republish(ChallengeEntity challenge, ChallengeVersionEntity version,
            boolean keepSchedule, LocalDateTime now) {
        if (!applyOpening(challenge, keepSchedule, now)) {
            return ChallengeViews.challenge(challenge, version);
        }
        challenge.setUpdatedAt(now);
        challenges.save(challenge);
        return ChallengeViews.challenge(challenge, version);
    }

    private boolean isPublishable(ChallengeEntity challenge, boolean gradingPlanActive) {
        try {
            requirePublishable(challenge, versions.current(challenge), gradingPlanActive);
            return true;
        } catch (IncompleteChallengeException notReady) {
            return false;
        }
    }

    private void requirePublishable(ChallengeEntity challenge, ChallengeVersionEntity version,
            boolean gradingPlanActive) {
        UUID id = challenge.getId();
        if (challenge.getType() == ChallengeType.THEORETICAL && !content.confirmTheoreticalIfAvailable(id)) {
            throw new IncompleteChallengeException(IncompleteChallengeException.THEORETICAL_CONTENT_NOT_CONFIRMED,
                    "Theoretical content has not been confirmed by Tema 04");
        }
        Optional<PublicationJournal> frozen = Optional.empty();
        if (challenge.getType() == ChallengeType.PRACTICAL && publicationRevision.enabled()) {
            // The journal replaces the content-exists GET for frozen drafts: nothing reaches the network
            // under this lock. A v1 draft Tema 05 declined to freeze keeps the legacy content check.
            frozen = publicationRevision.requireFrozen(challenge, version);
            boolean legacyDraft = frozen.map(row -> row.status() == PublicationRevisionStatus.LEGACY_DRAFT)
                    .orElse(false);
            if (legacyDraft && !content.confirmPracticalIfAvailable(id)) {
                throw new IncompleteChallengeException(IncompleteChallengeException.PRACTICAL_CONTENT_NOT_CONFIRMED,
                        "Practical content has not been confirmed by Tema 05");
            }
            // A confirmed freeze proves Tema 05 persisted the content, so a freeze that overtook the
            // content event attaches the content here, before the completeness check. The managed
            // version is updated in place, and the practical digest ignores the content reference.
            frozen.filter(row -> row.status() == PublicationRevisionStatus.CONFIRMED)
                    .ifPresent(row -> content.recordFreezeConfirmation(id));
        } else if (challenge.getType() == ChallengeType.PRACTICAL && !content.confirmPracticalIfAvailable(id)) {
            throw new IncompleteChallengeException(IncompleteChallengeException.PRACTICAL_CONTENT_NOT_CONFIRMED,
                    "Practical content has not been confirmed by Tema 05");
        }
        if (challenge.getType() == ChallengeType.PRACTICAL
                && AcademicVersions.definition(version).settings().gradingMode() != GradingMode.AUTOMATIC
                && gradingPlanActive) {
            // A plan is only honoured on the automatic path: publishing would leave every attempt refused.
            throw new GradingPlanModeConflictException();
        }
        if (AcademicVersions.definition(version).isIncomplete()) {
            throw new IncompleteChallengeException(IncompleteChallengeException.CHALLENGE_MATERIAL_MISSING,
                    "El desafío " + id + " está INCOMPLETO: falta asociar material");
        }
        frozen.ifPresent(publicationRevision::pin);
    }
}
