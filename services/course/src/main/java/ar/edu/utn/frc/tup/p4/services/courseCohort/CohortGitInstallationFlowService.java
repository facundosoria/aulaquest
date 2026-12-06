package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlow;
import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus;
import ar.edu.utn.frc.tup.p4.repositories.CohortGitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.GitInstallationFlowException.Reason;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Issues, consumes and cancels the single-use state that binds a GitHub App
 * installation callback to its cohort and actor.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CohortGitInstallationFlowService {

    /** Provider type handled by this flow. */
    public static final String PROVIDER_TYPE = "GITHUB";

    /** Lifetime of a pending installation state. */
    public static final Duration FLOW_TTL = Duration.ofMinutes(10);

    /** Length of the raw state exposed to the caller. */
    public static final int STATE_LENGTH = GitInstallationStateCodec.STATE_LENGTH;

    /** Generic message that does not reveal whether a state exists. */
    private static final String UNKNOWN_STATE_MSG = "Unknown or invalid installation state";

    /** Message used when the cohort already has a usable pending flow. */
    private static final String PENDING_FLOW_EXISTS_MSG =
            "An installation flow is already pending for this cohort";

    /** Persistence repository for installation flows. */
    private final CohortGitInstallationFlowRepository flowRepository;

    /** Codec that generates and hashes installation states. */
    private final GitInstallationStateCodec stateCodec;

    /**
     * Constructs the service with its persistence and codec dependencies.
     *
     * @param repository persistence repository for installation flows
     * @param codec state generator and hasher
     */
    public CohortGitInstallationFlowService(CohortGitInstallationFlowRepository repository,
                                            GitInstallationStateCodec codec) {
        this.flowRepository = repository;
        this.stateCodec = codec;
    }

    /**
     * Issues a new installation flow for a cohort and actor. An unexpired
     * pending flow is never cancelled or replaced, not even one started by
     * another actor: callers receive a controlled conflict instead. Expired
     * pending rows are replaced so the partial unique index cannot block the
     * new flow.
     *
     * @param courseCohortId cohort the installation belongs to
     * @param actorUserId user that starts the installation
     * @return raw state to send to the provider, its flow identifier and expiry
     */
    @Transactional
    public StartResult start(UUID courseCohortId, UUID actorUserId) {
        if (courseCohortId == null) {
            throw new IllegalArgumentException("Course cohort identifier is required");
        }
        if (actorUserId == null) {
            throw new IllegalArgumentException("Actor identifier is required");
        }
        Instant now = Instant.now();
        this.flowRepository.cancelExpiredPendingByCohort(courseCohortId, now);
        if (this.flowRepository.findPendingNonexpired(courseCohortId, now).isPresent()) {
            throw pendingFlowExists();
        }
        String state = this.stateCodec.newState();
        CohortGitInstallationFlow flow = CohortGitInstallationFlow.builder()
                .courseCohortId(courseCohortId)
                .actorUserId(actorUserId)
                .providerType(PROVIDER_TYPE)
                .stateHash(this.stateCodec.hash(state))
                .status(CohortGitInstallationFlowStatus.PENDING)
                .expiresAt(now.plus(FLOW_TTL))
                .createdDatetime(now)
                .lastUpdatedDatetime(now)
                .build();
        CohortGitInstallationFlow saved;
        try {
            saved = this.flowRepository.saveAndFlush(flow);
        } catch (DataIntegrityViolationException raceLost) {
            throw pendingFlowExists(raceLost);
        }
        return new StartResult(saved.getId(), state, saved.getExpiresAt());
    }

    /**
     * Validates that a state can still be used and returns the cohort and actor
     * bound to it without consuming the flow. The caller uses this before a
     * privileged remote verification so an invalid, expired, cancelled or
     * already consumed state never triggers that call.
     *
     * @param state raw state returned by start
     * @return cohort, actor and provider bound to the pending flow
     */
    @Transactional(readOnly = true)
    public PendingFlow requirePending(String state) {
        if (!this.stateCodec.isWellFormed(state)) {
            throw new GitInstallationFlowException(Reason.UNKNOWN_STATE, UNKNOWN_STATE_MSG);
        }
        CohortGitInstallationFlow flow = this.flowRepository
                .findByStateHash(this.stateCodec.hash(state))
                .orElseThrow(() -> new GitInstallationFlowException(Reason.UNKNOWN_STATE,
                        UNKNOWN_STATE_MSG));
        assertUsable(flow, Instant.now());
        return new PendingFlow(flow.getId(), flow.getCourseCohortId(), flow.getActorUserId(),
                flow.getProviderType());
    }

    /**
     * Commits the installation ID before remote verification. A failed terminal
     * cancellation can leave the flow pending, but cannot free it for another ID.
     * @param state raw state returned by start
     * @param installationId positive installation identifier from the callback
     */
    @Transactional
    public void claimVerification(String state, long installationId) {
        if (installationId <= 0) {
            throw new GitInstallationFlowException(Reason.INVALID_INSTALLATION,
                    "Installation identifier must be positive");
        }
        requirePending(state);
        int claimed = this.flowRepository.claimVerificationIfPending(
                this.stateCodec.hash(state), installationId, Instant.now());
        if (claimed == 0) {
            throw new GitInstallationFlowException(Reason.UNKNOWN_STATE, UNKNOWN_STATE_MSG);
        }
    }

    /**
     * Consumes a state exactly once and derives cohort and actor from the stored flow.
     * @param state raw state returned by start
     * @param installationId provider installation identifier from the callback
     * @return cohort, actor, provider and installation bound to the flow
     */
    @Transactional
    public Completion complete(String state, String installationId) {
        if (!this.stateCodec.isWellFormed(state)) {
            throw new GitInstallationFlowException(Reason.UNKNOWN_STATE, UNKNOWN_STATE_MSG);
        }
        if (installationId == null || installationId.isBlank()) {
            throw new GitInstallationFlowException(Reason.INVALID_INSTALLATION,
                    "Installation identifier is required");
        }
        CohortGitInstallationFlow flow = this.flowRepository
                .findByStateHash(this.stateCodec.hash(state))
                .orElseThrow(() -> new GitInstallationFlowException(Reason.UNKNOWN_STATE,
                        UNKNOWN_STATE_MSG));
        Instant now = Instant.now();
        assertUsable(flow, now);
        Long numericInstallationId = numericInstallationId(installationId.trim());
        assertVerificationBinding(flow, numericInstallationId);

        UUID flowId = flow.getId();
        UUID courseCohortId = flow.getCourseCohortId();
        UUID actorUserId = flow.getActorUserId();
        String providerType = flow.getProviderType();
        int consumed = this.flowRepository.consumeIfPendingAndNotExpired(flowId, now, numericInstallationId);
        if (consumed == 0) {
            CohortGitInstallationFlow current = this.flowRepository.findById(flowId)
                    .orElseThrow(() -> new GitInstallationFlowException(Reason.UNKNOWN_STATE,
                            UNKNOWN_STATE_MSG));
            assertUsable(current, now);
            assertVerificationBinding(current, numericInstallationId);
            throw new GitInstallationFlowException(Reason.ALREADY_CONSUMED,
                    "Installation state is no longer available");
        }
        return new Completion(flowId, courseCohortId, actorUserId, providerType, installationId.trim());
    }

    /**
     * Cancels a pending flow from the anonymous callback path, where no actor
     * is available. A malformed or unknown state is rejected with the same
     * controlled failure used for installation callbacks; an already consumed
     * or expired flow can never become pending again.
     *
     * @param state raw state returned by start
     */
    @Transactional
    public void cancelForCallback(String state) {
        if (!this.stateCodec.isWellFormed(state)) {
            throw new GitInstallationFlowException(Reason.UNKNOWN_STATE, UNKNOWN_STATE_MSG);
        }
        CohortGitInstallationFlow flow = this.flowRepository
                .findByStateHash(this.stateCodec.hash(state))
                .orElseThrow(() -> new GitInstallationFlowException(Reason.UNKNOWN_STATE,
                        UNKNOWN_STATE_MSG));
        Instant now = Instant.now();
        int cancelled = this.flowRepository.cancelIfPendingAndNotExpiredById(flow.getId(), now);
        if (cancelled == 0) {
            CohortGitInstallationFlow current = this.flowRepository.findById(flow.getId())
                    .orElseThrow(() -> new GitInstallationFlowException(Reason.UNKNOWN_STATE,
                            UNKNOWN_STATE_MSG));
            assertUsable(current, now);
            throw new GitInstallationFlowException(Reason.ALREADY_CONSUMED,
                    "Installation state is no longer available");
        }
    }

    /**
     * Cancels a pending flow owned by the actor. Cancelling an already
     * cancelled flow by the same actor is idempotent.
     *
     * @param state raw state returned by start
     * @param actorUserId actor that started the flow
     */
    @Transactional
    public void cancel(String state, UUID actorUserId) {
        if (!this.stateCodec.isWellFormed(state)) {
            throw new GitInstallationFlowException(Reason.UNKNOWN_STATE, UNKNOWN_STATE_MSG);
        }
        CohortGitInstallationFlow flow = this.flowRepository
                .findByStateHash(this.stateCodec.hash(state))
                .orElseThrow(() -> new GitInstallationFlowException(Reason.UNKNOWN_STATE,
                        UNKNOWN_STATE_MSG));
        if (actorUserId == null || !actorUserId.equals(flow.getActorUserId())) {
            throw new GitInstallationFlowException(Reason.ACTOR_MISMATCH,
                    "Installation flow belongs to another actor");
        }
        if (flow.getStatus() == CohortGitInstallationFlowStatus.CANCELLED) {
            return;
        }
        if (flow.getStatus() == CohortGitInstallationFlowStatus.CONSUMED) {
            throw new GitInstallationFlowException(Reason.ALREADY_CONSUMED,
                    "Installation state was already consumed");
        }
        Instant now = Instant.now();
        if (!flow.getExpiresAt().isAfter(now)) {
            throw new GitInstallationFlowException(Reason.EXPIRED,
                    "Installation state has expired");
        }
        int cancelled = this.flowRepository.cancelIfPendingAndNotExpired(flow.getId(), actorUserId, now);
        if (cancelled == 0) {
            CohortGitInstallationFlow current = this.flowRepository.findById(flow.getId())
                    .orElseThrow(() -> new GitInstallationFlowException(Reason.UNKNOWN_STATE,
                            UNKNOWN_STATE_MSG));
            if (current.getStatus() == CohortGitInstallationFlowStatus.CANCELLED) {
                return;
            }
            if (current.getStatus() == CohortGitInstallationFlowStatus.CONSUMED) {
                throw new GitInstallationFlowException(Reason.ALREADY_CONSUMED,
                        "Installation state was already consumed");
            }
            if (!current.getExpiresAt().isAfter(now)) {
                throw new GitInstallationFlowException(Reason.EXPIRED,
                        "Installation state has expired");
            }
            throw new GitInstallationFlowException(Reason.ALREADY_CONSUMED,
                    "Installation state is no longer available");
        }
    }

    private Long numericInstallationId(String installationId) {
        try {
            return Long.valueOf(installationId);
        } catch (NumberFormatException legacyIdentifier) {
            return null;
        }
    }

    private void assertVerificationBinding(CohortGitInstallationFlow flow, Long installationId) {
        if (flow.getVerificationInstallationId() != null
                && !flow.getVerificationInstallationId().equals(installationId)) {
            throw new GitInstallationFlowException(Reason.UNKNOWN_STATE, UNKNOWN_STATE_MSG);
        }
    }

    private GitInstallationFlowException pendingFlowExists() {
        return new GitInstallationFlowException(Reason.PENDING_FLOW_EXISTS, PENDING_FLOW_EXISTS_MSG);
    }

    private GitInstallationFlowException pendingFlowExists(Throwable cause) {
        return new GitInstallationFlowException(Reason.PENDING_FLOW_EXISTS, PENDING_FLOW_EXISTS_MSG, cause);
    }

    private void assertUsable(CohortGitInstallationFlow flow, Instant now) {
        if (flow.getStatus() == CohortGitInstallationFlowStatus.CONSUMED) {
            throw new GitInstallationFlowException(Reason.ALREADY_CONSUMED,
                    "Installation state was already consumed");
        }
        if (flow.getStatus() == CohortGitInstallationFlowStatus.CANCELLED) {
            throw new GitInstallationFlowException(Reason.CANCELLED,
                    "Installation state was cancelled");
        }
        if (!flow.getExpiresAt().isAfter(now)) {
            throw new GitInstallationFlowException(Reason.EXPIRED,
                    "Installation state has expired");
        }
    }

    /**
     * Raw state and expiry returned when a flow is started.
     *
     * @param flowId persisted flow identifier
     * @param state raw high-entropy state, returned only once
     * @param expiresAt instant after which the state is rejected
     */
    public record StartResult(UUID flowId, String state, Instant expiresAt) {
    }

    /**
     * Identity derived from a usable, still pending flow.
     *
     * @param flowId persisted flow identifier
     * @param courseCohortId cohort that started the flow
     * @param actorUserId user that started the flow
     * @param providerType provider type of the flow
     */
    public record PendingFlow(UUID flowId, UUID courseCohortId, UUID actorUserId, String providerType) {
    }

    /**
     * Identity derived from a successfully consumed flow.
     *
     * @param flowId persisted flow identifier
     * @param courseCohortId cohort that started the flow
     * @param actorUserId user that started the flow
     * @param providerType provider type of the flow
     * @param installationId installation identifier supplied by the callback
     */
    public record Completion(UUID flowId, UUID courseCohortId, UUID actorUserId,
                             String providerType, String installationId) {
    }
}
