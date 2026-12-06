package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalContentCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCopyOperationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeCopyOperationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Accepts copy-to-cohort requests and recovers them without a distributed transaction.
 *
 * <p>Each request reserves a stable destination draft and journals a copy operation in
 * one local transaction, calls Teóricos and Prácticos outside any transaction, then
 * finalizes in a second local transaction. A theoretical outcome that stays unknown is
 * retried by the recovery worker through the remote query, so timeouts, restarts and
 * failed commits never publish a half-copied challenge. This orchestrator holds no
 * transaction itself; every boundary lives in {@link ChallengeCopyTransactions}.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class ChallengeCopyService {
    /** Copy lifecycle incidents. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeCopyService.class);

    /** Shift cap keeping the exponential backoff inside long arithmetic. */
    private static final int BACKOFF_SHIFT_CAP = 20;

    /** Nanoseconds in one millisecond. */
    private static final long NANOS_PER_MILLISECOND = 1_000_000L;

    /** Remote code keeping an operation pending instead of failing it. */
    private static final String THEORETICAL_UNKNOWN_CODE = "THEORETICAL_COPY_UNAVAILABLE";

    /** Attempts an operation may use before it fails; about two hours at the default backoff. */
    public static final int MAX_ATTEMPTS = 24;

    /** Failure code of an operation that used all its attempts without progressing. */
    public static final String EXHAUSTED_CODE = "CHALLENGE_COPY_RETRIES_EXHAUSTED";

    /** Transactional copy steps. */
    private final ChallengeCopyTransactions steps;
    /** Authoritative Tema 04 transport. */
    private final GatewayTheoreticalChallengeClient theoretical;
    /** Tema 05 copy and publication freeze. */
    private final ChallengeCopyPracticalStep practicalStep;
    /** Recovery tuning. */
    private final ChallengeCopyProperties recovery;
    /** Application clock for retry decisions. */
    private final Clock clock;
    /** Operation journal reads. */
    private final ChallengeCopyOperationRepository operations;
    /** Destination type lookup. */
    private final ChallengeRepository challenges;

    /**
     * Observable copy state shared with the HTTP layer and the frontend.
     * @param operationId operation identity
     * @param destinationId reserved destination challenge
     * @param destinationCourseCohortId course cohort the copy lands in
     * @param sourceChallengeId origin challenge the copy was taken from
     * @param sourceVersion origin academic version number
     * @param status current operation state
     * @param error last sanitized failure, null unless failed
     */
    public record CopyOperationView(UUID operationId, UUID destinationId, UUID destinationCourseCohortId,
            UUID sourceChallengeId, Integer sourceVersion, CopyOperationStatus status, String error) {
    }

    /**
     * Outcome of a copy request: the observable state plus replay information the HTTP
     * layer needs to distinguish a fresh 201 from a replayed 200.
     * @param operation current operation state
     * @param replayed whether an existing operation answered this request
     */
    public record CopyRequestResult(CopyOperationView operation, boolean replayed) {
    }

    /**
     * Requests a copy of a published challenge into another course cohort. Replays are
     * safe: the same key with the same data returns the same operation, while the same
     * key with other data is a conflict.
     * @param requester requesting person; the copy lands in their organization
     * @param sourceId origin challenge
     * @param destinationCourseCohortId course cohort the copy lands in
     * @param idempotencyKey client-generated request key
     * @return current operation state and replay flag; pending when the remote outcome stays unknown
     */
    public CopyRequestResult requestCopy(CurrentUser requester, UUID sourceId, UUID destinationCourseCohortId,
            String idempotencyKey) {
        requireKey(idempotencyKey);
        ChallengeCopyTransactions.AcceptOutcome accepted;
        try {
            accepted = steps.accept(requester, sourceId, destinationCourseCohortId, idempotencyKey);
        } catch (DataIntegrityViolationException race) {
            // The losing transaction has rolled back before reading the winner.
            accepted = steps.existing(requester, sourceId, destinationCourseCohortId, idempotencyKey)
                    .orElseThrow(() -> race);
        }
        return new CopyRequestResult(drive(accepted.operationId()), accepted.replayed());
    }

    /**
     * Recovers pending operations whose backoff already elapsed. Safe across replicas:
     * the loser of an optimistic race simply observes the winner's outcome.
     * @return recovered operations this page
     */
    public int recoverDue() {
        List<ChallengeCopyOperationEntity> due = operations
                .findByStatusAndNextRetryAtBeforeOrderByNextRetryAtAsc(CopyOperationStatus.PENDING,
                        LocalDateTime.now(clock), PageRequest.ofSize(Math.max(1, recovery.batchSize())));
        int recovered = 0;
        for (ChallengeCopyOperationEntity operation : due) {
            try {
                drive(operation.getId());
                recovered++;
            } catch (ObjectOptimisticLockingFailureException concurrent) {
                LOGGER.debug("CHALLENGE_COPY_RACE operationId={}", operation.getId());
            } catch (RuntimeException failure) {
                LOGGER.warn("CHALLENGE_COPY_RECOVERY_FAILED operationId={}", operation.getId(), failure);
                // Back off and eventually fail: otherwise the next page re-drives it and the peers again.
                postpone(operation.getId(), operation.getRetryCount());
            }
        }
        return recovered;
    }

    /**
     * Reads one operation of the requesting person in their organization.
     * Anything else looks missing.
     * @param requester requesting person
     * @param organizationId organization of the caller
     * @param operationId operation identity
     * @return current operation state
     */
    public CopyOperationView operation(UUID requester, UUID organizationId, UUID operationId) {
        ChallengeCopyOperationEntity operation = reload(operationId);
        if (!operation.getRequesterId().equals(requester)
                || !operation.getOrganizationId().equals(organizationId)) {
            throw new ChallengeCopyException("CHALLENGE_COPY_NOT_FOUND", HttpStatus.NOT_FOUND,
                    "Copy operation not found: " + operationId);
        }
        return view(operation);
    }

    private CopyOperationView drive(UUID operationId) {
        ChallengeCopyOperationEntity operation = reload(operationId);
        if (operation.getStatus() != CopyOperationStatus.PENDING) {
            return view(operation);
        }
        ChallengeEntity destination = challenges.findById(operation.getDestinationChallengeId())
                .orElseThrow(() -> new ChallengeCopyException("CHALLENGE_COPY_NOT_FOUND", HttpStatus.NOT_FOUND,
                        "Copy destination not found: " + operation.getDestinationChallengeId()));
        Optional<String> contentId = destination.getType() == ChallengeType.THEORETICAL
                ? copyTheoretical(operation)
                : practicalStep.copy(operation, destination);
        if (contentId.isEmpty()) {
            return postpone(operation);
        }
        try {
            return view(steps.complete(operation.getId(), contentId.get()));
        } catch (ObjectOptimisticLockingFailureException | DataIntegrityViolationException concurrent) {
            return view(reload(operationId));
        } catch (IncompleteChallengeException notReady) {
            // The copy is confirmed but not publishable yet: retry within the attempt bound.
            LOGGER.warn("CHALLENGE_COPY_NOT_PUBLISHABLE operationId={} code={}", operationId, notReady.getMessage());
            return postpone(operation);
        }
    }

    private Optional<String> copyTheoretical(ChallengeCopyOperationEntity operation) {
        Optional<TheoreticalContentDescriptorResponse> descriptor;
        try {
            descriptor = theoretical.describe(operation.getSourceChallengeId(), operation.getOrganizationId());
        } catch (TheoreticalAttemptProvisioningException unavailable) {
            if (unavailable.getStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
                return Optional.empty();
            }
            throw originInvalid(operation, unavailable);
        }
        if (descriptor.isEmpty() || descriptor.get().sourceRevision() == null) {
            throw failDefinitive(operation, "THEORETICAL_COPY_ORIGIN_INVALID", HttpStatus.NOT_FOUND,
                    "Tema 04 has no content for this origin");
        }
        TheoreticalContentCopyRequest expected = new TheoreticalContentCopyRequest(descriptor.get().sourceRevision(),
                operation.getDestinationChallengeId(), operation.getRequesterId());
        try {
            return Optional.of(theoretical.copyContent(operation.getSourceChallengeId().toString(), expected,
                    operation.getOrganizationId()).contentId());
        } catch (TheoreticalContentCopyException remote) {
            if (THEORETICAL_UNKNOWN_CODE.equals(remote.getCode())) {
                return Optional.empty();
            }
            // Definitive rejection: confirm whether Tema 04 created the copy before failing,
            // so a lost-response retry never discards content it already owns.
            try {
                TheoreticalContentCopyRequest confirm = new TheoreticalContentCopyRequest(
                        descriptor.get().sourceRevision(), operation.getDestinationChallengeId(),
                        operation.getRequesterId());
                Optional<String> confirmed = theoretical.findCopy(confirm, operation.getOrganizationId())
                        .map(copy -> copy.contentId());
                if (confirmed.isPresent()) {
                    return confirmed;
                }
            } catch (TheoreticalContentCopyException unconfirmed) {
                return Optional.empty();
            }
            steps.fail(operation.getId(), remote.getCode());
            throw remote;
        }
    }

    private TheoreticalContentCopyException originInvalid(ChallengeCopyOperationEntity operation, Throwable cause) {
        steps.fail(operation.getId(), "THEORETICAL_COPY_ORIGIN_INVALID");
        return new TheoreticalContentCopyException("THEORETICAL_COPY_ORIGIN_INVALID", HttpStatus.CONFLICT,
                "Tema 04 could not describe the origin content", cause);
    }

    private TheoreticalContentCopyException failDefinitive(ChallengeCopyOperationEntity operation, String code,
            HttpStatus status, String detail) {
        steps.fail(operation.getId(), code);
        return new TheoreticalContentCopyException(code, status, detail);
    }

    private CopyOperationView postpone(ChallengeCopyOperationEntity operation) {
        return postpone(operation.getId(), operation.getRetryCount());
    }

    private CopyOperationView postpone(UUID operationId, int retries) {
        try {
            return view(steps.postpone(operationId, LocalDateTime.now(clock).plusNanos(backoffNanos(retries + 1)),
                    MAX_ATTEMPTS, EXHAUSTED_CODE));
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            return view(reload(operationId));
        }
    }

    private ChallengeCopyOperationEntity reload(UUID operationId) {
        return operations.findById(operationId).orElseThrow(() -> new ChallengeCopyException(
                "CHALLENGE_COPY_NOT_FOUND", HttpStatus.NOT_FOUND, "Copy operation not found: " + operationId));
    }

    private static CopyOperationView view(ChallengeCopyOperationEntity operation) {
        return new CopyOperationView(operation.getId(), operation.getDestinationChallengeId(),
                operation.getDestinationCourseCohortId(), operation.getSourceChallengeId(),
                operation.getSourceVersion(), operation.getStatus(), operation.getLastError());
    }

    private static void requireKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw ValidationException.required("Copy requests require an idempotency key", "idempotencyKey");
        }
        ChallengeCreationIdempotency.validate(idempotencyKey);
    }

    private long backoffNanos(int retries) {
        long doubling = 1L << Math.min(Math.max(retries, 1), BACKOFF_SHIFT_CAP);
        long delay = Math.multiplyExact(Math.max(1L, recovery.baseDelayMs()), doubling);
        return Math.min(Math.max(1L, recovery.maxDelayMs()), delay) * NANOS_PER_MILLISECOND;
    }
}
