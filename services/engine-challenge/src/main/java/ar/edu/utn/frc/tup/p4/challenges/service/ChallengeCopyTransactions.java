package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeWriteContentionException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCopyOperationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeCopyOperationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional steps behind the copy-to-cohort orchestration. Every public method
 * owns exactly one local transaction; the orchestrator calls them from outside any
 * transaction and performs the remote calls between steps, so no proxy
 * self-invocation can silently drop a boundary.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCopyTransactions {
    /** Stable identity persistence. */
    private final ChallengeRepository challenges;
    /** Academic snapshots. */
    private final AcademicVersions versions;
    /** Brief exclusive access to the origin. */
    private final ChallengeWriteLock locks;
    /** Operation journal. */
    private final ChallengeCopyOperationRepository operations;
    /** Read and write rules of origin and destination cohort. */
    private final ChallengeAccess access;
    /** Destination content confirmation without duplicate effects. */
    private final ContentConfirmation content;
    /** Publication of the copied draft. */
    private final ChallengePublicationTransactions publication;
    /** Current-rule validation for the reusable academic configuration. */
    private final DefinitionValidation validation;
    /** Application clock. */
    private final Clock clock;

    /**
     * Accepted operation identity.
     * @param operationId operation identity to drive
     * @param replayed whether an existing operation answered instead of a new one
     */
    public record AcceptOutcome(UUID operationId, boolean replayed) {
    }

    /**
     * Accepts a request, reserving the destination challenge and journaling a pending
     * operation. A replay returns the known operation; an A3-A reuse returns the copy
     * already completed for the same origin and destination cohort.
     * @param requester requesting person; the copy lands in their organization
     * @param sourceId origin challenge
     * @param destinationCourseCohortId course cohort the copy lands in
     * @param key client-generated request key
     * @return accepted operation identity and whether this call replayed it
     */
    @Transactional
    public AcceptOutcome accept(CurrentUser requester, UUID sourceId, UUID destinationCourseCohortId, String key) {
        Optional<AcceptOutcome> replay = existing(requester, sourceId, destinationCourseCohortId, key);
        if (replay.isPresent()) {
            return replay.get();
        }
        ChallengeEntity observed = requireSource(sourceId, requester);
        requireSourceAccess(observed, requester);
        requireDestinationAccess(destinationCourseCohortId, requester);
        ChallengeEntity source = lockSource(observed, requester);
        Optional<AcceptOutcome> reused = completedCopy(requester.id(), sourceId, destinationCourseCohortId);
        if (reused.isPresent()) {
            return reused.get();
        }
        requirePublished(source);
        return start(requester, source, destinationCourseCohortId, key);
    }

    /** Reads a replay in a clean transaction after a losing reservation rolled back.
     * @param requester scoped caller
     * @param sourceId expected origin
     * @param destinationCourseCohortId expected destination cohort
     * @param key scoped idempotency key
     * @return matching operation if already accepted
     */
    @Transactional(readOnly = true)
    public Optional<AcceptOutcome> existing(CurrentUser requester, UUID sourceId, UUID destinationCourseCohortId,
            String key) {
        return operations.findByOrganizationIdAndRequesterIdAndIdempotencyKey(
                requester.organizationId(), requester.id(), key)
                .map(known -> new AcceptOutcome(
                        replay(known, requester.organizationId(), sourceId, destinationCourseCohortId), true));
    }

    /**
     * Integrates the confirmed remote copies and publishes the destination challenge.
     * @param operationId operation identity
     * @param contentId confirmed destination content
     * @return completed operation
     */
    @Transactional
    public ChallengeCopyOperationEntity complete(UUID operationId, String contentId) {
        ChallengeCopyOperationEntity operation = reload(operationId);
        if (operation.getStatus() != CopyOperationStatus.PENDING) {
            return operation;
        }
        UUID destination = operation.getDestinationChallengeId();
        ChallengeEntity copy = access.find(destination);
        if (copy.getType() == ChallengeType.THEORETICAL) {
            content.recordTheoreticalConfirmation(destination);
        } else {
            content.recordPracticalConfirmation(destination);
        }
        if (copy.isAutoPublish()) {
            publication.publishCopiedDraft(destination, operation.getRequesterId());
        }
        operation.setDestinationContentId(contentId);
        operation.setStatus(CopyOperationStatus.COMPLETED);
        operation.setUpdatedAt(LocalDateTime.now(clock));
        return operations.save(operation);
    }

    /**
     * Schedules the next attempt of an operation that could not progress, or fails it once
     * it has used its attempts, so a stuck operation never keeps being driven forever.
     * @param operationId operation identity
     * @param nextRetry earliest instant for the next attempt
     * @param maxAttempts attempts after which the operation fails
     * @param exhaustedCode sanitized failure code recorded when attempts run out
     * @return postponed or failed operation
     */
    @Transactional
    public ChallengeCopyOperationEntity postpone(UUID operationId, LocalDateTime nextRetry, int maxAttempts,
            String exhaustedCode) {
        ChallengeCopyOperationEntity operation = reload(operationId);
        if (operation.getStatus() != CopyOperationStatus.PENDING) {
            return operation;
        }
        operation.setRetryCount(operation.getRetryCount() + 1);
        operation.setUpdatedAt(LocalDateTime.now(clock));
        if (operation.getRetryCount() >= maxAttempts) {
            return failAndRelease(operation, exhaustedCode);
        }
        operation.setNextRetryAt(nextRetry);
        return operations.save(operation);
    }

    /**
     * Closes an operation whose remote outcome is definitively unusable. The reserved
     * destination draft is archived so it never lingers as an orphan; content a peer
     * may already hold for it stays unreachable because nothing links to the archive.
     * @param operationId operation identity
     * @param code sanitized failure code
     * @return failed operation
     */
    @Transactional
    public ChallengeCopyOperationEntity fail(UUID operationId, String code) {
        ChallengeCopyOperationEntity operation = reload(operationId);
        if (operation.getStatus() != CopyOperationStatus.PENDING) {
            return operation;
        }
        operation.setUpdatedAt(LocalDateTime.now(clock));
        return failAndRelease(operation, code);
    }

    private ChallengeCopyOperationEntity failAndRelease(ChallengeCopyOperationEntity operation, String code) {
        operation.setStatus(CopyOperationStatus.FAILED);
        operation.setLastError(code);
        challenges.findById(operation.getDestinationChallengeId())
                .filter(destination -> destination.getStatus() == ChallengeStatus.DRAFT)
                .ifPresent(destination -> {
                    destination.setStatus(ChallengeStatus.ARCHIVED);
                    destination.setArchivedAt(LocalDateTime.now(clock));
                    challenges.save(destination);
                });
        return operations.save(operation);
    }

    /** Confirms a replay of one external key and refuses another copy under that key.
     * @param known accepted operation carrying the key
     * @param organizationId organization of the caller
     * @param sourceId origin the request asks for
     * @param destinationCourseCohortId destination cohort the request asks for
     * @return identity of the replayed operation
     */
    private UUID replay(ChallengeCopyOperationEntity known, UUID organizationId, UUID sourceId,
            UUID destinationCourseCohortId) {
        if (!organizationId.equals(known.getOrganizationId())) {
            throw new ChallengeNotFoundException(sourceId);
        }
        if (!known.getSourceChallengeId().equals(sourceId)
                || !known.getDestinationCourseCohortId().equals(destinationCourseCohortId)) {
            throw new ChallengeCopyException("CHALLENGE_COPY_KEY_CONFLICT", HttpStatus.CONFLICT,
                    "Idempotency key " + known.getIdempotencyKey() + " already requests another copy");
        }
        return known.getId();
    }

    private ChallengeEntity requireSource(UUID sourceId, CurrentUser requester) {
        ChallengeEntity source = access.find(sourceId);
        if (!source.belongsTo(requester.organizationId())) {
            throw new ChallengeNotFoundException(sourceId);
        }
        return source;
    }

    private void requireSourceAccess(ChallengeEntity source, CurrentUser requester) {
        if (requester.admin()) {
            return;
        }
        boolean allowed = source.getCourseCohortId() == null
                ? source.getAuthorId().equals(requester.id())
                : access.writesCohort(source.getCourseCohortId(), requester);
        if (!allowed) {
            throw new ChallengeCopyException("CHALLENGE_COPY_SOURCE_FORBIDDEN", HttpStatus.FORBIDDEN,
                    "The caller may not copy this challenge: a cohort challenge requires an active "
                            + "PROFESSOR or GESTOR assignment in the origin cohort, and a challenge "
                            + "without a cohort belongs to its author");
        }
    }

    private void requireDestinationAccess(UUID destinationCourseCohortId, CurrentUser requester) {
        // Every role, admins included: the cohort must exist in the caller's organization, and the
        // caller must teach it. An admin does not copy content into a cohort they do not teach.
        if (!access.cohortInOrganization(destinationCourseCohortId, requester)) {
            throw new ChallengeCopyException("CHALLENGE_COPY_DESTINATION_NOT_FOUND", HttpStatus.NOT_FOUND,
                    "Destination course cohort not found: " + destinationCourseCohortId);
        }
        if (!access.teachesCohort(destinationCourseCohortId, requester)) {
            throw new ChallengeCopyException("CHALLENGE_COPY_DESTINATION_FORBIDDEN", HttpStatus.FORBIDDEN,
                    "The caller is not an active PROFESSOR or GESTOR of the destination course cohort "
                            + destinationCourseCohortId + ": ask for a teaching assignment there before copying");
        }
    }

    private ChallengeEntity lockSource(ChallengeEntity observed, CurrentUser requester) {
        UUID organization = observed.getOrganizationId();
        UUID author = observed.getAuthorId();
        String cohort = observed.getCourseCohortId();
        ChallengeEntity locked = locks.acquire(observed.getId(), requester.organizationId())
                .orElseThrow(() -> new ChallengeNotFoundException(observed.getId()));
        // Courses grants were a preflight snapshot; never refresh them while holding the row lock.
        if (!locked.hasOwnership(organization, author, cohort)) {
            throw new ChallengeWriteContentionException(null);
        }
        return locked;
    }

    /**
     * The copy this person already asked for of this origin into this cohort, finished or still
     * running. The origin lock is released when the first request commits with its operation PENDING,
     * so a second request with another idempotency key (a double click, another tab) must join that
     * one. Only the person's own copies join: an operation can be read only by who requested it.
     * @param requesterId person asking for the copy
     * @param sourceId origin challenge
     * @param destinationCourseCohortId destination course cohort
     * @return the operation to answer with, if one exists
     */
    private Optional<AcceptOutcome> completedCopy(UUID requesterId, UUID sourceId,
            UUID destinationCourseCohortId) {
        return operations.findBySourceChallengeIdAndDestinationCourseCohortIdAndStatusInOrderByCreatedAtDesc(
                        sourceId, destinationCourseCohortId,
                        List.of(CopyOperationStatus.PENDING, CopyOperationStatus.COMPLETED)).stream()
                .filter(operation -> requesterId.equals(operation.getRequesterId()))
                .filter(operation -> alive(operation.getDestinationChallengeId()))
                .findFirst()
                .map(operation -> new AcceptOutcome(operation.getId(), true));
    }

    private boolean alive(UUID destinationId) {
        return challenges.findById(destinationId)
                .map(destination -> destination.getStatus() != ChallengeStatus.ARCHIVED)
                .orElse(false);
    }

    private static void requirePublished(ChallengeEntity source) {
        if (source.getStatus() != ChallengeStatus.PUBLISHED) {
            throw new ChallengeCopyException("CHALLENGE_COPY_SOURCE_NOT_PUBLISHED", HttpStatus.CONFLICT,
                    "Only a published challenge can be copied into another course cohort");
        }
    }

    private AcceptOutcome start(CurrentUser requester, ChallengeEntity source, UUID destinationCourseCohortId,
            String key) {
        UUID professor = requester.id();
        LocalDateTime now = LocalDateTime.now(clock);
        ChallengeVersionEntity origin = versions.current(source);
        AcademicDefinition copied = copiedDefinition(source, origin);
        UUID destinationId = UUID.randomUUID();
        challenges.save(ChallengeEntity.builder().id(destinationId).organizationId(requester.organizationId())
                .authorId(professor).courseCohortId(destinationCourseCohortId.toString())
                .type(source.getType()).status(ChallengeStatus.DRAFT).currentVersion(1)
                .createdBy(professor).createdAt(now).autoPublish(source.isAutoPublish())
                .ideTutorial(source.isIdeTutorial())
                .sourceChallengeId(source.getId()).sourceVersion(origin.getVersionNumber())
                .sourceAuthorId(source.getAuthorId()).build());
        versions.initial(destinationId, copied, professor, now);
        ChallengeCopyOperationEntity operation = ChallengeCopyOperationEntity.builder().id(UUID.randomUUID())
                .organizationId(requester.organizationId()).idempotencyKey(key).requesterId(professor)
                .destinationChallengeId(destinationId).destinationCourseCohortId(destinationCourseCohortId)
                .sourceChallengeId(source.getId()).sourceVersion(origin.getVersionNumber())
                .sourceAuthorId(source.getAuthorId()).status(CopyOperationStatus.PENDING)
                .retryCount(0).nextRetryAt(now).createdAt(now).build();
        operations.saveAndFlush(operation);
        return new AcceptOutcome(operation.getId(), false);
    }

    private AcademicDefinition copiedDefinition(ChallengeEntity source, ChallengeVersionEntity origin) {
        AcademicDefinition definition = AcademicVersions.definition(origin);
        // Reusable configuration only: no mandatory flag, due date or content reference travels.
        ChallengeSettings reusable = validation.settings(ChallengeViews.settings(origin), source.getType());
        return new AcademicDefinition(AcademicDefinition.plainTitleForCopy(definition.title()),
                definition.description(), definition.difficulty(), definition.retries(),
                definition.approvalThreshold(), null, null, reusable, XpSemantics.forNewVersion(reusable.xp()));
    }

    private ChallengeCopyOperationEntity reload(UUID operationId) {
        return operations.findById(operationId).orElseThrow(() -> new ChallengeCopyException(
                "CHALLENGE_COPY_NOT_FOUND", HttpStatus.NOT_FOUND, "Copy operation not found: " + operationId));
    }
}
