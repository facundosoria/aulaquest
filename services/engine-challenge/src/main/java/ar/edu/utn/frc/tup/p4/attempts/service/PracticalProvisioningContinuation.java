package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalProvisioningProperties;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReconciliationRequiredException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Continues saved practical openings without holding a transaction during HTTP. */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class PracticalProvisioningContinuation {
    /** Contract reason written when the preparation budget is exhausted. */
    private static final String PREPARATION_TIMEOUT = "PREPARATION_TIMEOUT";
    /** Contract reason written when the provider definitively fails. */
    private static final String PROVIDER_TERMINAL_FAILURE = "PROVIDER_TERMINAL_FAILURE";
    /** Contract reason written when the absolute deadline arrives before activation. */
    private static final String ABSOLUTE_DEADLINE_BEFORE_ACTIVATION = "ABSOLUTE_DEADLINE_BEFORE_ACTIVATION";
    /** Contract reason written when the activation is definitively refused. */
    private static final String ACTIVATION_REFUSED = "ACTIVATION_REFUSED";
    /** Contract reason written when the peer holds another activation identity. */
    private static final String ACTIVATION_IDENTITY_MISMATCH = "ACTIVATION_IDENTITY_MISMATCH";
    /** Contract reason written when the READY desktop wait reaches its technical lifetime. */
    private static final String DESKTOP_WAIT_LIFETIME_EXPIRED = "DESKTOP_WAIT_LIFETIME_EXPIRED";
    /** Reasons Motor records for a technical abort. {@code DESKTOP_WAIT_LIFETIME_EXPIRED} is also
     * owned by Tema 05: a peer-reported abort under it is finalized locally, never sent back. */
    private static final Set<String> CONTRACT_REASONS = Set.of(PREPARATION_TIMEOUT, PROVIDER_TERMINAL_FAILURE,
            ABSOLUTE_DEADLINE_BEFORE_ACTIVATION, ACTIVATION_REFUSED, ACTIVATION_IDENTITY_MISMATCH,
            DESKTOP_WAIT_LIFETIME_EXPIRED);
    /** Reasons Practical owns and only records: never sent as a command. */
    private static final Set<String> PRACTICAL_OWNED_ABORT_REASON = Set.of(DESKTOP_WAIT_LIFETIME_EXPIRED);
    /** What Motor records that Tema 05 accepts as a command. Derived from {@link #CONTRACT_REASONS}
     * so a reason added to one and not to the other can never drift silently. */
    private static final Set<String> SENDABLE_ABORT_REASONS = CONTRACT_REASONS.stream()
            .filter(reason -> !PRACTICAL_OWNED_ABORT_REASON.contains(reason))
            .collect(Collectors.toUnmodifiableSet());
    /** Detail prefix kept for provider failures. */
    private static final String PROVISIONING_FAILED_PREFIX = "PRACTICAL_PROVISIONING_FAILED: ";
    /** Structured problem member carrying the actionable upstream cause code. */
    private static final String PROBLEM_CODE = "code";
    /** Activation answer code for an explicit no-apply session/readiness rejection. */
    private static final String ACTIVATION_PENDING = "PRACTICAL_ACTIVATION_PENDING";
    /** Activation answer code for an already applied activation. */
    private static final String ALREADY_ACTIVATED = "PRACTICAL_ALREADY_ACTIVATED";
    /** Activation answer code for an activation identity conflict. */
    private static final String ACTIVATION_CONFLICT = "PRACTICAL_ACTIVATION_CONFLICT";
    /** Activation answer code for a deadline rejection. */
    private static final String ACTIVATION_DEADLINE_PASSED = "PRACTICAL_ACTIVATION_DEADLINE_PASSED";

    /** Durable retry diagnostics. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PracticalProvisioningContinuation.class);

    /** Locked persistence checkpoints. */
    private final PracticalProvisioningTransactions checkpoints;
    /** Shared activation and pinned academic terms. */
    private final AttemptOpeningTransactions opening;
    /** Accounting and Tema 05 transport operations. */
    private final AttemptOpeningOperations operations;
    /** Same-transaction cancellation and closure outbox. */
    private final AttemptExceptionalClosure closure;
    /** Timeout for pending asynchronous openings. */
    private final AsyncProvisioningProperties properties;
    /** Technical workspace lifetime for unlimited attempts. */
    private final PracticalProvisioningProperties workspaceProperties;
    /** Application clock used for timeout decisions. */
    private final Clock clock;

    /** Creates the asynchronous opening continuation.
     * @param persistence locked provisioning checkpoints
     * @param openingTransactions activation and pinned academic terms
     * @param externalOperations Accounting and content operations
     * @param exceptionalClosure cancellation use case
     * @param settings asynchronous timeout settings
     * @param workspaceSettings technical workspace lifetime
     * @param timeSource application clock
     */
    @SuppressWarnings("PMD.CommentSize")
    public PracticalProvisioningContinuation(
            PracticalProvisioningTransactions persistence,
            AttemptOpeningTransactions openingTransactions,
            AttemptOpeningOperations externalOperations,
            AttemptExceptionalClosure exceptionalClosure,
            AsyncProvisioningProperties settings,
            PracticalProvisioningProperties workspaceSettings,
            Clock timeSource) {
        checkpoints = persistence;
        opening = openingTransactions;
        operations = externalOperations;
        closure = exceptionalClosure;
        properties = settings;
        workspaceProperties = workspaceSettings;
        clock = timeSource;
    }

    /** Drains a pending opening, even after disabling new async openings.
     * @param attemptId saved asynchronous attempt
     * @return the latest attempt
     */
    public AttemptEntity reconcile(UUID attemptId) {
        return continueOpening(attemptId);
    }

    /** Retries a durable technical abort whose acknowledgement is still missing.
     * @param attemptId closed attempt whose abort was requested
     */
    public void retryAbort(UUID attemptId) {
        AttemptEntity current = checkpoints.find(attemptId);
        if (current.getPracticalAbortRequestedAt() == null || current.getPracticalAbortConfirmedAt() != null) {
            return;
        }
        String reason = contractReason(current.getPracticalAbortReason());
        if (!SENDABLE_ABORT_REASONS.contains(reason)) {
            // Practical owns this reason and expires the workspace itself, so it asked Motor to
            // stop asking: a command under it is refused until Practical records its own. The
            // attempt is already closed, so there is nothing left to chase — unless an activation
            // whose answer was lost is still open, where the peer's status is the only fence.
            if (current.getActivationStartedAt() == null) {
                confirmLocalAbort(attemptId, reason);
                return;
            }
            if (peerAlreadyAborted(context(current, false))) {
                confirmLocalAbort(attemptId, reason);
            }
            return;
        }
        AttemptProvisioningContext context = context(current, false);
        try {
            operations.abortPractical(context, abortKey(attemptId, reason), reason, null);
            checkpoints.confirmAbort(attemptId);
        } catch (PracticalAttemptProvisioningException failure) {
            if (peerAlreadyAborted(context)) {
                checkpoints.confirmAbort(attemptId);
                return;
            }
            LOGGER.debug("PRACTICAL_ABORT_RETRY_DEFERRED attemptId={}", attemptId);
        }
    }

    @SuppressWarnings("PMD.CognitiveComplexity")
    private AttemptEntity continueOpening(UUID attemptId) {
        AttemptEntity current = checkpoints.find(attemptId);
        if (!pending(current) || current.isReleaseReconciliationRequired()) {
            return current;
        }
        // A remote activation may have succeeded even when its answer was lost. Reconcile it
        // before any release or abort can close the attempt.
        if (current.getActivationStartedAt() != null) {
            return reconcileActivation(current);
        }
        // An explicit no-apply or an ambiguous reservation answer leaves the round owed to
        // Accounting. Finish that release before any fresh decision or closure so a reconnect
        // cannot skip it, without extending the technical deadline that still bounds the wait.
        if (current.getReleaseRequestedAt() != null && current.getReleaseConfirmedAt() == null) {
            AttemptProvisioningContext context = context(current, false);
            PracticalWorkspaceStatus status = operations.practicalProvisioningStatus(context);
            if (status.aborted()) {
                return peerAborted(current, status);
            }
            if (status.activatedAt() != null) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_IDENTITY_MISMATCH",
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Tema 05 reports an activation while a release is owed", null, false);
            }
            current = completeRelease(current, context);
            if (!pending(current) || current.isReleaseReconciliationRequired()) {
                return current;
            }
            if (current.getPracticalAbortRequestedAt() == null) {
                if (deadlinePassed(context, status)) {
                    return abort(current, deadlineReason(status),
                            "The pre-activation wait reached its technical lifetime");
                }
                return current;
            }
        }
        // A remote abort was already requested. Its effect must be fenced or known before the
        // local closure and compensation happen.
        if (current.getPracticalAbortRequestedAt() != null) {
            return completeAbort(current);
        }
        if (preparationExpired(current) && current.getProvisioningRequestedAt() == null) {
            return abort(current, PREPARATION_TIMEOUT, PREPARATION_TIMEOUT);
        }
        AttemptProvisioningContext context = context(current, true);
        current = checkpoints.saveWorkspaceDeadline(attemptId, context.deadline());
        if (!pending(current)) {
            return current;
        }
        PracticalWorkspaceStatus status = provisionOrRead(current, context);
        if (status.aborted()) {
            return peerAborted(current, status);
        }
        if (status.state() == PracticalWorkspaceStatus.State.FAILED) {
            String code = status.failureCode() == null ? "PRACTICAL_PROVISIONING_FAILED" : status.failureCode();
            opening.recordPracticalWorkspaceFailure(attemptId, code, null);
            return abort(current, PROVIDER_TERMINAL_FAILURE,
                    PROVISIONING_FAILED_PREFIX + code);
        }
        current = checkpoints.acknowledgeProvisioning(attemptId);
        if (!pending(current)) {
            return current;
        }
        if (status.state() == PracticalWorkspaceStatus.State.READY) {
            current = checkpoints.recordWorkspaceReady(attemptId);
        }
        if (!pending(current)) {
            return current;
        }
        if (status.state() != PracticalWorkspaceStatus.State.READY) {
            if (preparationExpired(current)) {
                return abort(current, PREPARATION_TIMEOUT, PREPARATION_TIMEOUT);
            }
            return current;
        }
        return activateIfPossible(current, context, status);
    }

    private AttemptEntity reconcileActivation(AttemptEntity current) {
        AttemptProvisioningContext context = context(current, false);
        PracticalWorkspaceStatus status;
        try {
            status = operations.practicalProvisioningStatus(context);
        } catch (PracticalAttemptProvisioningException failure) {
            if (isDefinitive(failure)) {
                return abort(current, activationReason(failure), activationDetail(failure));
            }
            // The remote activation outcome is unknown: keep the attempt pending instead of
            // cancelling a data plane that may still be active.
            throw failure;
        }
        if (status.aborted()) {
            return peerAborted(current, status);
        }
        if (status.state() == PracticalWorkspaceStatus.State.FAILED) {
            return abort(current, PROVIDER_TERMINAL_FAILURE, PROVISIONING_FAILED_PREFIX
                    + (status.failureCode() == null ? "PRACTICAL_PROVISIONING_FAILED" : status.failureCode()));
        }
        if (status.activatedAt() != null) {
            if (current.getActivationKey() != null
                    && current.getActivationKey().equals(status.activationKey())) {
                return opening.confirmAsyncActivation(current.getId(), current.getActivationKey());
            }
            // A remote activation exists under another identity. Never cancel or refund it; keep
            // the attempt pending and surface the identity mismatch for reconciliation.
            throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_IDENTITY_MISMATCH",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tema 05 reports an activation that does not match the persisted attempt", null, false);
        }
        if (deadlinePassed(context, status)) {
            return abort(current, deadlineReason(status),
                    "The pre-activation wait reached its technical lifetime");
        }
        return sendActivation(current, context, status);
    }

    private AttemptEntity activateIfPossible(AttemptEntity attempt, AttemptProvisioningContext context,
            PracticalWorkspaceStatus status) {
        AttemptEntity current = attempt;
        if (deadlinePassed(context, status)) {
            return abort(current, deadlineReason(status),
                    "The pre-activation wait reached its technical lifetime");
        }
        if (!Boolean.TRUE.equals(status.activationSupported())
                || status.activationRequired() == null
                || status.desktopRequired() == null) {
            // An older peer or any unknown capability field never activates; the attempt stays
            // pending, bounded by the deadline checked above.
            return current;
        }
        boolean remotelyGated = Boolean.TRUE.equals(status.activationRequired());
        if (remotelyGated && Boolean.TRUE.equals(status.desktopRequired())
                && !Boolean.TRUE.equals(status.desktopConnected())) {
            return current;
        }
        current = reserveIfNeeded(current, context);
        if (!pending(current) || current.getReservationConfirmedAt() == null
                || current.getPracticalAbortRequestedAt() != null) {
            // An unsettled reservation or a pending abort never starts the academic clock.
            return current;
        }
        LocalDateTime startedAt = current.getActivationStartedAt();
        if (startedAt == null) {
            startedAt = LocalDateTime.now(clock);
            LocalDateTime deadline = opening.activationExpiresAt(current, startedAt);
            current = checkpoints.saveActivationIntent(current.getId(), UUID.randomUUID(), startedAt, deadline);
            if (!pending(current) || current.getActivationKey() == null
                    || current.getReleaseRequestedAt() != null || current.isReleaseReconciliationRequired()) {
                return current;
            }
        }
        if (!remotelyGated) {
            // Inline/browser attempts are not gated by the remote activation: start locally.
            return opening.confirmAsyncActivation(current.getId(), current.getActivationKey());
        }
        return sendActivation(current, context, status);
    }

    private AttemptEntity reserveIfNeeded(AttemptEntity attempt, AttemptProvisioningContext context) {
        if (attempt.getReservationConfirmedAt() != null) {
            return attempt;
        }
        boolean accountingReservation = attempt.getCategory() != ChallengeCategory.RECOVERY;
        AttemptEntity current = checkpoints.beginReservation(attempt.getId(), accountingReservation);
        if (!pending(current) || current.getReservationConfirmedAt() != null
                || current.getReleaseRequestedAt() != null || current.isReleaseReconciliationRequired()
                || current.getPracticalAbortRequestedAt() != null) {
            return current;
        }
        if (current.getReservationGeneration() == null) {
            return reserveWithoutRounds(current, context, accountingReservation);
        }
        ReservationOutcome reservation;
        Optional<List<UUID>> pinned = parsePinned(current.getPinnedItemInstanceIds());
        try {
            reservation = !accountingReservation
                    ? new ReservationOutcome(null, List.of())
                    : operations.reserve(context, pinned.orElse(null), current.getReservationGeneration());
        } catch (AccountingReservationRejectedException failure) {
            boolean reconciliation = AccountingReconciliationRequiredException.REASON.equals(failure.getReason());
            AttemptEntity rejected = checkpoints.rejectReservation(attempt.getId(), current.getReservationGeneration(),
                    reconciliation, UUID.randomUUID());
            if (rejected == null) {
                return checkpoints.find(attempt.getId());
            }
            if (reconciliation) {
                throw new AccountingReconciliationRequiredException(failure);
            }
            // A concurrent reservation of this round may still succeed; fence it before closing.
            abort(rejected, ACTIVATION_REFUSED, failure.getCode() + ": " + failure.getReason());
            throw failure;
        }
        return checkpoints.confirmReservation(attempt.getId(), reservation, attempt.getCategory(),
                accountingReservation ? current.getReservationGeneration() : null);
    }

    private AttemptEntity reserveWithoutRounds(AttemptEntity current, AttemptProvisioningContext context,
            boolean accountingReservation) {
        UUID attemptId = current.getId();
        ReservationOutcome reservation;
        try {
            reservation = accountingReservation ? operations.reserve(context) : new ReservationOutcome(null, List.of());
        } catch (AccountingReservationRejectedException failure) {
            boolean reconciliation = AccountingReconciliationRequiredException.REASON.equals(failure.getReason());
            AttemptEntity rejected = checkpoints.rejectReservation(attemptId, null, reconciliation, null);
            if (reconciliation) {
                throw new AccountingReconciliationRequiredException(failure);
            }
            if (rejected != null && rejected.getPracticalAbortConfirmedAt() == null) {
                abort(rejected, ACTIVATION_REFUSED, failure.getCode() + ": " + failure.getReason());
            } else if (rejected != null) {
                return rejected;
            }
            throw failure;
        }
        return checkpoints.confirmReservation(attemptId, reservation, current.getCategory(), null);
    }

    private AttemptEntity releaseIfOwed(AttemptEntity attempt, AttemptProvisioningContext context) {
        if (attempt.getReservationGeneration() == null
                || (attempt.getReservationConfirmedAt() == null
                        && attempt.getReservationRequestedAt() == null)) {
            // Only the round protocol can release without closing the attempt.
            return attempt;
        }
        AttemptEntity current = checkpoints.beginRelease(attempt.getId(), UUID.randomUUID());
        if (current.isReleaseReconciliationRequired() || current.getActivationStartedAt() != null
                || current.getReleaseConfirmedAt() != null
                || current.getReleaseRequestedAt() == null) {
            return current;
        }
        return completeRelease(current, context);
    }

    private AttemptEntity completeRelease(AttemptEntity current, AttemptProvisioningContext context) {
        Integer generation = current.getReservationGeneration();
        if (generation == null) {
            throw new AccountingReservationException("ACCOUNTING_RESERVATION_RELEASE_UNFENCED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "The reservation round is unknown; the release is not attempted");
        }
        try {
            operations.releasePractical(context, generation, current.getReleaseKey());
        } catch (AccountingReconciliationRequiredException failure) {
            checkpoints.requireReleaseReconciliation(current.getId(), generation, current.getReleaseKey());
            throw failure;
        }
        return checkpoints.confirmRelease(current.getId(), generation, current.getReleaseKey());
    }

    private AttemptEntity sendActivation(AttemptEntity current, AttemptProvisioningContext context,
            PracticalWorkspaceStatus status) {
        UUID key = current.getActivationKey();
        try {
            PracticalAttemptActivationResponse ack = operations.activatePractical(context, key,
                    instantOf(current.getActivationStartedAt()), instantOf(current.getActivationDeadline()),
                    status.desktopSessionId());
            if (!current.getId().equals(ack.attemptId()) || !key.equals(ack.activationKey())) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_INVALID_RESPONSE",
                        HttpStatus.BAD_GATEWAY, "Tema 05 returned an activation for another attempt");
            }
            return opening.confirmAsyncActivation(current.getId(), key);
        } catch (PracticalAttemptProvisioningException failure) {
            if (ALREADY_ACTIVATED.equals(failure.getCode())
                    || ACTIVATION_CONFLICT.equals(failure.getCode())) {
                return reconcileToActive(current);
            }
            if (ACTIVATION_PENDING.equals(failure.getCode())) {
                // A reconnect can reuse the original reservation. Only an existing round needs
                // a release before trying again.
                AttemptEntity cleared = checkpoints.clearActivationIntent(current.getId(), key);
                return current.getReservationGeneration() == null ? cleared : releaseIfOwed(cleared, context);
            }
            if (isDefinitive(failure)) {
                return abort(current, activationReason(failure), activationDetail(failure));
            }
            throw failure;
        }
    }

    private PracticalWorkspaceStatus provisionOrRead(AttemptEntity attempt, AttemptProvisioningContext context) {
        try {
            return attempt.getProvisioningRequestedAt() == null
                    ? operations.provisionPracticalAsync(context) : operations.practicalProvisioningStatus(context);
        } catch (PracticalAttemptProvisioningException failure) {
            opening.recordPracticalWorkspaceFailure(attempt.getId(), failure.upstreamCode(),
                    failure.upstreamHttpStatus());
            if (isDefinitive(failure)) {
                abort(attempt, PROVIDER_TERMINAL_FAILURE, provisioningFailureDetail(failure));
            }
            throw failure;
        }
    }

    private AttemptEntity abort(AttemptEntity attempt, String reason, String detail) {
        String selected = contractReason(reason);
        checkpoints.markAbortRequested(attempt.getId(), selected);
        AttemptEntity latest = checkpoints.find(attempt.getId());
        if (latest.getStatus() == AttemptStatus.STARTED) {
            // A concurrent activation won; the technical abort must not touch it.
            return latest;
        }
        return completeAbort(latest, selected, detail);
    }

    // Finalizes locally an abort Tema 05 already performed, without echoing it back. The peer's
    // own status is the abort acknowledgement, and the reasons it owns (such as
    // DESKTOP_WAIT_LIFETIME_EXPIRED) are not commands Motor may send, so sending the abort again
    // would only be refused and retried forever.
    private AttemptEntity peerAborted(AttemptEntity attempt, PracticalWorkspaceStatus status) {
        String reason = contractReason(status.technicalAbortReason());
        checkpoints.markAbortRequested(attempt.getId(), reason);
        AttemptEntity latest = checkpoints.find(attempt.getId());
        if (latest.getStatus() == AttemptStatus.STARTED) {
            // A concurrent activation won; the technical abort must not touch it.
            return latest;
        }
        // The peer's status is the fence acknowledgement: nothing is sent back to Tema 05.
        checkpoints.confirmAbort(attempt.getId());
        return closeFenced(latest, context(latest, false), peerAbortDetail(status));
    }

    // Whether Tema 05 already reports the attempt aborted; an unreadable status counts as unknown.
    private boolean peerAlreadyAborted(AttemptProvisioningContext context) {
        try {
            PracticalWorkspaceStatus status = operations.practicalProvisioningStatus(context);
            return status != null && status.aborted();
        } catch (PracticalAttemptProvisioningException unknown) {
            return false;
        }
    }

    private AttemptEntity completeAbort(AttemptEntity current) {
        return completeAbort(current, contractReason(current.getPracticalAbortReason()),
                current.getWorkspacePreparationError());
    }

    // A local confirmation carries no peer acknowledgement, so it is logged: without it a
    // practical_abort_confirmed_at set here is indistinguishable from a real one.
    private void confirmLocalAbort(UUID attemptId, String reason) {
        LOGGER.info("PRACTICAL_ABORT_CONFIRMED_LOCALLY attemptId={} reason={}", attemptId, reason);
        checkpoints.confirmAbort(attemptId);
    }

    // Finishes an abort under a reason Practical owns instead of sending a command it refuses
    // until it records its own. An activation whose answer was lost is the exception: Practical
    // may still apply it, so only its own status closes that one — closing earlier would cancel
    // and refund a data plane that can still start.
    private AttemptEntity closeOwnedAbort(AttemptEntity current, AttemptProvisioningContext context,
            String reason, String detail) {
        if (current.getActivationStartedAt() != null && !peerAlreadyAborted(context)) {
            return current;
        }
        confirmLocalAbort(current.getId(), reason);
        return closeFenced(current, context, detail);
    }

    private AttemptEntity completeAbort(AttemptEntity current, String selectedReason, String selectedDetail) {
        String reason = contractReason(selectedReason);
        String detail = selectedDetail == null || selectedDetail.isBlank() ? reason : selectedDetail;
        AttemptProvisioningContext context = context(current, false);
        if (current.getPracticalAbortConfirmedAt() == null && !SENDABLE_ABORT_REASONS.contains(reason)) {
            return closeOwnedAbort(current, context, reason, detail);
        }
        if (current.getPracticalAbortConfirmedAt() == null) {
            try {
                operations.abortPractical(context, abortKey(current.getId(), reason), reason, detail);
                checkpoints.confirmAbort(current.getId());
            } catch (PracticalAttemptProvisioningException failure) {
                if (ALREADY_ACTIVATED.equals(failure.getCode())) {
                    return reconcileToActive(current);
                }
                if (!peerAlreadyAborted(context)) {
                    // The remote abort effect is unknown. Do not close or compensate locally; the
                    // sweep retries this same abort key until the remote effect is known.
                    throw failure;
                }
                // Tema 05 aborted the attempt on its own (and may refuse to repeat it under a
                // reason it owns): the remote effect is known, so stop retrying the command.
                checkpoints.confirmAbort(current.getId());
            }
        }
        return closeFenced(current, context, detail);
    }

    private AttemptEntity closeFenced(AttemptEntity current, AttemptProvisioningContext context, String detail) {
        AttemptEntity closing = current;
        if (current.getReservationRequestedAt() != null && current.getReservationConfirmedAt() == null) {
            // Settle the unknown response before closing. The original protocol replays the
            // same attempt reservation so the abort event has the snapshot it must release.
            closing = current.getReservationGeneration() == null
                    ? reserveWithoutRounds(current, context, true) : releaseIfOwed(current, context);
            if (!pending(closing) || closing.isReleaseReconciliationRequired()) {
                return closing;
            }
        }
        boolean closed = closure.closeProvisioningAsCancelled(closing.getId(), detail);
        AttemptEntity latest = checkpoints.find(closing.getId());
        if (!closed && latest.getStatus() == AttemptStatus.STARTED) {
            return latest;
        }
        // When the closure is deferred (reservation in flight) the row stays pending; the sweep
        // calls completeAbort again and closes as soon as the snapshot is settled.
        return latest;
    }

    private AttemptEntity reconcileToActive(AttemptEntity current) {
        AttemptProvisioningContext context = context(current, false);
        PracticalWorkspaceStatus status = operations.practicalProvisioningStatus(context);
        if (status.activatedAt() != null && current.getActivationKey() != null
                && current.getActivationKey().equals(status.activationKey())) {
            return opening.confirmAsyncActivation(current.getId(), current.getActivationKey());
        }
        // Never cancel or refund a remote activation we cannot correlate; leave it pending.
        throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_IDENTITY_MISMATCH",
                HttpStatus.SERVICE_UNAVAILABLE,
                "Tema 05 reports an activation that does not match the persisted attempt", null, false);
    }

    private static Optional<List<UUID>> parsePinned(String value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value.isBlank()) {
            return Optional.of(List.of());
        }
        List<UUID> ids = new ArrayList<>();
        for (String part : value.split(",")) {
            if (!part.isBlank()) {
                ids.add(UUID.fromString(part.trim()));
            }
        }
        return Optional.of(List.copyOf(ids));
    }

    private static boolean isDefinitive(PracticalAttemptProvisioningException failure) {
        // A validated problem (or the explicit provider rejection) is the definitive answer even
        // when the transport status is BAD_GATEWAY; retryable 503/network answers never close.
        return failure.closesProvisioning()
                || (failure.getStatus() == HttpStatus.BAD_GATEWAY
                        && (failure instanceof PracticalAttemptProblemException
                                || "PRACTICAL_ATTEMPT_REJECTED".equals(failure.getCode())));
    }

    private static String activationReason(PracticalAttemptProvisioningException failure) {
        if (ACTIVATION_DEADLINE_PASSED.equals(failure.getCode())) {
            return ABSOLUTE_DEADLINE_BEFORE_ACTIVATION;
        }
        if (ACTIVATION_CONFLICT.equals(failure.getCode())
                || ALREADY_ACTIVATED.equals(failure.getCode())) {
            return ACTIVATION_IDENTITY_MISMATCH;
        }
        return ACTIVATION_REFUSED;
    }

    private static String activationDetail(PracticalAttemptProvisioningException failure) {
        return failure.getCode() == null ? ACTIVATION_REFUSED : ACTIVATION_REFUSED + ": " + failure.getCode();
    }

    private static String peerAbortDetail(PracticalWorkspaceStatus status) {
        return status.technicalAbortReason() == null ? "Tema 05 aborted the practical preparation"
                : "Tema 05 aborted the practical preparation (" + status.technicalAbortReason() + ")";
    }

    private static String provisioningFailureDetail(PracticalAttemptProvisioningException failure) {
        if (failure instanceof PracticalAttemptProblemException problem) {
            Object upstreamCode = problem.getProblem().getProperties().get(PROBLEM_CODE);
            if (upstreamCode != null) {
                return PROVISIONING_FAILED_PREFIX + upstreamCode;
            }
        }
        return failure.getCode();
    }

    private static String contractReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return PROVIDER_TERMINAL_FAILURE;
        }
        String normalized = reason.trim().toUpperCase(Locale.ROOT);
        return CONTRACT_REASONS.contains(normalized) ? normalized : PROVIDER_TERMINAL_FAILURE;
    }

    private static UUID abortKey(UUID attemptId, String reason) {
        return UUID.nameUUIDFromBytes((attemptId + ":" + reason).getBytes(StandardCharsets.UTF_8));
    }

    private boolean preparationExpired(AttemptEntity attempt) {
        LocalDateTime now = LocalDateTime.now(clock);
        return attempt.getWorkspaceReadyAt() == null
                && !attempt.getCreatedAt().plus(properties.timeout()).isAfter(now);
    }

    private String deadlineReason(PracticalWorkspaceStatus status) {
        Instant absolute = status.absoluteDeadlineAt();
        if (absolute != null && !LocalDateTime.now(clock).isBefore(
                LocalDateTime.ofInstant(absolute, clock.getZone()))) {
            return ABSOLUTE_DEADLINE_BEFORE_ACTIVATION;
        }
        return DESKTOP_WAIT_LIFETIME_EXPIRED;
    }

    private boolean deadlinePassed(AttemptProvisioningContext context, PracticalWorkspaceStatus status) {
        Instant deadline = status.technicalDeadlineAt() == null ? context.deadline() : status.technicalDeadlineAt();
        return deadline != null && !LocalDateTime.now(clock).isBefore(
                LocalDateTime.ofInstant(deadline, clock.getZone()));
    }

    private boolean pending(AttemptEntity attempt) {
        return attempt.getStatus() == AttemptStatus.PROVISIONING
                && Boolean.FALSE.equals(attempt.getCountsTowardBudget());
    }

    private Instant instantOf(LocalDateTime value) {
        return value == null ? null : value.atZone(clock.getZone()).toInstant();
    }

    private AttemptProvisioningContext context(AttemptEntity attempt, boolean freezeTutor) {
        var terms = opening.provisioningTerms(attempt);
        boolean llmAllowed = attempt.getCategory() == ChallengeCategory.RECOVERY || !freezeTutor
                ? terms.llmAllowed()
                : opening.freezeTutor(attempt.getId(), terms.llmAllowed());
        boolean freezes = attempt.getCategory() != ChallengeCategory.RECOVERY && freezeTutor;
        AiPolicy aiPolicy = freezes
                ? opening.freezeAiPolicy(attempt.getId(), llmAllowed)
                : opening.effectiveAiPolicy(attempt, llmAllowed);
        Instant deadline = attempt.getWorkspaceDeadline();
        if (deadline == null) {
            deadline = terms.deadline() == null
                    ? attempt.getCreatedAt().plusHours(workspaceProperties.getWorkspaceDeadlineHours())
                            .atZone(clock.getZone()).toInstant()
                    : terms.deadline();
        }
        return new AttemptProvisioningContext(
            attempt.getId(), attempt.getOrganizationId(), attempt.getChallengeId(), attempt.getStudentId(),
            attempt.getCourseId(), attempt.getCategory(), ChallengeType.PRACTICAL, terms.lifeAtStake(),
            deadline, terms.itemPolicy(), terms.onTimeLimit(), terms.isExam(), llmAllowed,
            terms.gradingMode(), attempt.getPublicationId(), terms.aiRoles(),
            attempt.getCourseSectionId(), aiPolicy, AiPolicyRules.mode(Boolean.TRUE.equals(terms.isExam())));
    }
}
