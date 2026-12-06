package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.ChangeSetValidator.ExpectedChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.application.ChangeSetValidator.InvalidChangeSetException;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringLlmProperties;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmClient;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmContractException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmExpiredException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmTransientException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmRequestResponse;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmStatusResponse;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Durable dispatcher and reconciler of the authoring operations. It claims a
 * pending operation with a fencing token before the HTTP call, writes every
 * transition with that token, and only publishes a proposal through the
 * operation row lock, so a stale or repeated worker cannot change a terminal
 * decision or create two proposals.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AuthoringOperationDispatcher {

    /** Logger; never logs content. */
    private static final Logger LOG = LoggerFactory.getLogger(AuthoringOperationDispatcher.class);

    /** States a status poll may transition. */
    private static final Set<AuthoringOperationStatus> POLLED = Set.of(
            AuthoringOperationStatus.ACCEPTED,
            AuthoringOperationStatus.GENERATING);

    /** Rows handled by one sweep. */
    private static final int BATCH_SIZE = 20;

    /** Maximum exponent used by the dispatch backoff. */
    private static final int MAX_BACKOFF_SHIFT = 5;

    /** First dispatch backoff, in milliseconds. */
    private static final long INITIAL_BACKOFF_MILLIS = 1_000L;

    /** Largest dispatch backoff. */
    private static final long MAX_BACKOFF_MILLIS = 30_000L;

    /** Largest jitter added to a dispatch backoff. */
    private static final long MAX_JITTER_MILLIS = 500L;

    /** Accepted syntax of a peer failure code. */
    private static final Pattern SAFE_CODE = Pattern.compile("[A-Za-z0-9_]{1,64}");

    /**
     * Stable authoring codes of the LLM failure codes this service knows. The LLM publishes
     * upper-snake codes; this service stores lower-snake wire codes. An unmapped but safe code
     * is propagated lowercased instead of being hidden behind a generic provider failure.
     */
    private static final Map<String, String> REMOTE_FAILURE_CODES = Map.of(
            "INVALID_CHANGE_SET", PracticalErrorCode.PRACTICAL_AUTHORING_CHANGE_SET_INVALID.code(),
            "AI_DISABLED", PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE.code(),
            "BUDGET_EXHAUSTED", PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE.code(),
            "DEPLOYMENT_UNAVAILABLE", PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(),
            "PROVIDER_TIMEOUT", PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(),
            "PROVIDER_UNAVAILABLE", PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(),
            "PROVIDER_REJECTED", PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(),
            "ATTEMPTS_EXHAUSTED", PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(),
            "AUTHORING_FAILED", PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code());

    /** Remote status of a durable request whose change set is ready. */
    private static final String REMOTE_READY = "READY";

    /** Remote status of a durable request still queued. */
    private static final String REMOTE_PENDING = "PENDING";

    /** Remote status of a durable request being generated. */
    private static final String REMOTE_GENERATING = "GENERATING";

    /** Remote status of a durable request that failed. */
    private static final String REMOTE_FAILED = "FAILED";

    /** Remote status of a durable request that expired. */
    private static final String REMOTE_EXPIRED = "EXPIRED";

    /** Durable operations. */
    private final AuthoringOperationRepository operations;

    /** Proposal publisher. */
    private final AuthoringProposalService proposals;

    /** LLM M2M client. */
    private final AuthoringLlmClient client;

    /** Change set validator. */
    private final ChangeSetValidator validator;

    /** Time source. */
    private final Clock clock;

    /** M2M and scheduling configuration. */
    private final AuthoringLlmProperties properties;

    /** Single background thread of the after-commit hand-off. */
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "authoring-dispatch");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Registers the after-commit hand-off of a newly persisted operation.
     * @param operationId the operation id
     */
    public void submitAfterCommit(String operationId) {
        if (!properties.isDispatchEnabled()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    executor.execute(() -> dispatchOperation(operationId));
                }
            });
        } else {
            executor.execute(() -> dispatchOperation(operationId));
        }
    }

    /** Sweeps the operations pending dispatch. */
    @Scheduled(fixedDelayString = "${app.authoring.llm.dispatch-interval:2s}")
    public void dispatchPending() {
        if (!properties.isDispatchEnabled()) {
            return;
        }
        List<AuthoringOperationEntity> due = operations.findDueForDispatch(
                AuthoringOperationStatus.PENDING_DISPATCH, clock.instant(), PageRequest.of(0, BATCH_SIZE));
        due.forEach(operation -> dispatchOperation(operation.getId()));
    }

    /** Sweeps the accepted operations waiting for a remote status. */
    @Scheduled(fixedDelayString = "${app.authoring.llm.poll-interval:3s}")
    public void pollPending() {
        if (!properties.isDispatchEnabled()) {
            return;
        }
        List<AuthoringOperationEntity> due = operations.findDueForPoll(POLLED, clock.instant(),
                PageRequest.of(0, BATCH_SIZE));
        due.forEach(operation -> pollOperation(operation.getId()));
    }

    /**
     * Dispatches one operation. The claim is written before the HTTP call and
     * fences every transition that follows it.
     * @param operationId the operation id
     */
    public void dispatchOperation(String operationId) {
        Instant claimedAt = clock.instant();
        String token = UUID.randomUUID().toString();
        if (operations.claimForDispatch(operationId, AuthoringOperationStatus.PENDING_DISPATCH, claimedAt,
                claimedAt.plus(properties.getDispatchLease()), token) == 0) {
            return;
        }
        AuthoringOperationEntity operation = operations.findById(operationId).orElse(null);
        if (operation == null) {
            return;
        }
        Instant now = clock.instant();
        if (!now.isBefore(operation.getExpiresAt())) {
            operations.markExpiredFenced(operationId, token, AuthoringOperationStatus.PENDING_DISPATCH,
                    AuthoringOperationStatus.EXPIRED, now);
            return;
        }
        if (operation.getDispatchAttempts() > properties.getMaxDispatchAttempts()) {
            operations.markFailedFenced(operationId, token,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(), now);
            return;
        }
        try {
            LlmRequestResponse response = client.submit(operation);
            String requestId = response == null ? null : response.durableRequestId();
            if (requestId == null || requestId.isBlank()) {
                throw new AuthoringLlmContractException("The LLM did not return a durable request id");
            }
            Instant completedAt = clock.instant();
            operations.markAcceptedFenced(operationId, token, requestId,
                    completedAt.plus(properties.getPollInterval()), completedAt);
        } catch (AuthoringLlmTransientException transientFailure) {
            retryDispatch(operation, token, transientFailure, clock.instant());
        } catch (AuthoringLlmExpiredException expired) {
            operations.markExpiredFenced(operationId, token, AuthoringOperationStatus.PENDING_DISPATCH,
                    AuthoringOperationStatus.EXPIRED, clock.instant());
        } catch (AuthoringLlmContractException contract) {
            failDispatch(operation, token, clock.instant());
        } catch (RuntimeException unexpected) {
            LOG.warn("Authoring dispatch of {} failed with {}", operationId, unexpected.getClass().getSimpleName());
            retryDispatch(operation, token, null, clock.instant());
        }
    }

    /**
     * Polls one accepted operation and publishes its proposal when the change
     * set is ready.
     * @param operationId the operation id
     */
    public void pollOperation(String operationId) {
        AuthoringOperationEntity operation = operations.findById(operationId).orElse(null);
        if (operation == null || !POLLED.contains(operation.getStatus())) {
            return;
        }
        Instant claimedAt = clock.instant();
        String token = UUID.randomUUID().toString();
        if (operations.claimForPoll(operationId, POLLED, claimedAt,
                claimedAt.plus(properties.getDispatchLease()), token) == 0) {
            return;
        }
        if (!claimedAt.isBefore(operation.getExpiresAt())) {
            operations.markExpiredIfPolled(operationId, token, AuthoringOperationStatus.EXPIRED, claimedAt);
            return;
        }
        settleRemote(operation, token, () -> client.status(operation));
    }

    /**
     * Settles an operation from an event, through the fenced path of a poll.
     * @param remoteRequestId the durable LLM request id
     * @param courseCohortId cohort stated by the event
     * @param challengeId challenge stated by the event
     * @param status the terminal remote status
     * @param failureCode safe failure code, when FAILED
     * @return whether an operation was settled
     */
    public boolean onRemoteStatus(String remoteRequestId, String courseCohortId, String challengeId,
            String status, String failureCode) {
        AuthoringOperationEntity operation = operations.findByRemoteRequestId(remoteRequestId).orElse(null);
        if (operation == null || !POLLED.contains(operation.getStatus())) {
            return false;
        }
        if (!operation.getCourseCohortId().equals(courseCohortId)
                || !operation.getChallengeId().equals(challengeId)) {
            throw new IllegalArgumentException("The event does not match the operation it names");
        }
        Instant claimedAt = clock.instant();
        String token = UUID.randomUUID().toString();
        if (operations.claimForEvent(operation.getId(), POLLED, claimedAt,
                claimedAt.plus(properties.getDispatchLease()), token) == 0) {
            return false;
        }
        if (!claimedAt.isBefore(operation.getExpiresAt())) {
            operations.markExpiredIfPolled(operation.getId(), token, AuthoringOperationStatus.EXPIRED, claimedAt);
            return false;
        }
        settleRemote(operation, token,
                () -> new LlmStatusResponse(remoteRequestId, status, failureCode));
        return true;
    }

    private void settleRemote(AuthoringOperationEntity operation, String token,
            Supplier<LlmStatusResponse> statusSource) {
        String operationId = operation.getId();
        try {
            reconcile(operation, statusSource.get(), token, clock.instant());
        } catch (AuthoringLlmExpiredException expired) {
            operations.markExpiredIfPolled(operationId, token, AuthoringOperationStatus.EXPIRED, clock.instant());
        } catch (InvalidChangeSetException invalid) {
            operations.markFailedIfPolled(operationId, token, AuthoringOperationStatus.FAILED,
                    PracticalErrorCode.PRACTICAL_AUTHORING_CHANGE_SET_INVALID.code(), clock.instant());
        } catch (AuthoringLlmTransientException transientFailure) {
            Instant now = clock.instant();
            operations.schedulePollIfPolled(operationId, token, nextPoll(now, transientFailure), now);
        } catch (AuthoringLlmContractException contract) {
            operations.markFailedIfPolled(operationId, token, AuthoringOperationStatus.FAILED,
                    PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(), clock.instant());
        } catch (AuthoringException terminal) {
            LOG.warn("Authoring operation {} changed while reconciling: {}", operationId,
                    terminal.getCode().code());
        } catch (RuntimeException unexpected) {
            LOG.warn("Authoring poll of {} failed with {}", operationId, unexpected.getClass().getSimpleName());
            Instant now = clock.instant();
            operations.schedulePollIfPolled(operationId, token, now.plus(properties.effectivePollInterval()), now);
        }
    }

    private void reconcile(AuthoringOperationEntity operation, LlmStatusResponse status, String token,
            Instant now) {
        String remote = status == null ? null : status.status();
        if (REMOTE_READY.equals(remote)) {
            String raw = client.changeSet(operation);
            ChangeSet changeSet = validator.validate(raw, expected(operation));
            proposals.publish(operation.getId(), changeSet, token);
            return;
        }
        if (REMOTE_PENDING.equals(remote) || REMOTE_GENERATING.equals(remote)) {
            operations.markGeneratingIfPolled(operation.getId(), token, AuthoringOperationStatus.GENERATING,
                    now.plus(properties.effectivePollInterval()), now);
            return;
        }
        if (REMOTE_FAILED.equals(remote)) {
            operations.markFailedIfPolled(operation.getId(), token, AuthoringOperationStatus.FAILED,
                    safeCode(status.failureCode()), now);
            return;
        }
        if (REMOTE_EXPIRED.equals(remote)) {
            operations.markExpiredIfPolled(operation.getId(), token, AuthoringOperationStatus.EXPIRED, now);
            return;
        }
        operations.markFailedIfPolled(operation.getId(), token, AuthoringOperationStatus.FAILED,
                PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(), now);
    }

    private void retryDispatch(AuthoringOperationEntity operation, String token,
            AuthoringLlmTransientException failure, Instant now) {
        if (operation.getDispatchAttempts() >= properties.getMaxDispatchAttempts()) {
            failDispatch(operation, token, now);
            return;
        }
        Duration delay = failure == null ? null : failure.getRetryAfter();
        Instant next = delay != null && !delay.isNegative() ? now.plus(delay) : backoff(operation, now);
        operations.scheduleDispatchFenced(operation.getId(), token, next,
                PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(), now);
    }

    private void failDispatch(AuthoringOperationEntity operation, String token, Instant now) {
        operations.markFailedFenced(operation.getId(), token,
                PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code(), now);
    }

    private Instant backoff(AuthoringOperationEntity operation, Instant now) {
        int shift = Math.min(Math.max(operation.getDispatchAttempts() - 1, 0), MAX_BACKOFF_SHIFT);
        long delay = Math.min(INITIAL_BACKOFF_MILLIS << shift, MAX_BACKOFF_MILLIS);
        long jitter = ThreadLocalRandom.current().nextLong(MAX_JITTER_MILLIS);
        return now.plusMillis(delay + jitter);
    }

    private Instant nextPoll(Instant now, AuthoringLlmTransientException failure) {
        Duration requested = failure.getRetryAfter();
        if (requested != null && !requested.isNegative()) {
            return now.plus(requested);
        }
        return now.plus(properties.effectivePollInterval());
    }

    private static ExpectedChangeSet expected(AuthoringOperationEntity operation) {
        return new ExpectedChangeSet(operation.getRemoteRequestId(), operation.getCourseCohortId(),
                operation.getChallengeId(), operation.getBaseRevision(), operation.getSnapshotSha256(),
                AuthoringWireJson.readManifest(operation.getSnapshot()));
    }

    private static String safeCode(String remoteCode) {
        if (remoteCode == null || !SAFE_CODE.matcher(remoteCode).matches()) {
            return PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE.code();
        }
        return REMOTE_FAILURE_CODES.getOrDefault(remoteCode, remoteCode.toLowerCase(Locale.ROOT));
    }

    /** Releases the dispatcher thread when the context stops. */
    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
