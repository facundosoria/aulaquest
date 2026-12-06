package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.GitInstallationFlow;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.configs.GitIntegrationProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Transactional lifecycle of the single-use installation state, scoped by
 * organization. It keeps the state hash, the pending check, the installation id
 * binding, the validated return path and the atomic consume in one place, so the
 * orchestration service never needs to trust a browser supplied id or tenant.
 */
@Service
@RequiredArgsConstructor
public class GitInstallationFlowService {

    /** Message for every failure of the state, so it does not reveal which one it was. */
    public static final String INVALID_STATE_MESSAGE =
            "The installation state is invalid, expired or already used";

    /** Message for a second simultaneous flow of the same organization. */
    public static final String PENDING_FLOW_MESSAGE =
            "There is already a pending installation for this organization";

    /** Message for a return path outside the settings frontend route. */
    public static final String INVALID_RETURN_PATH_MESSAGE =
            "return_path must be a relative /o/<slug>/admin/settings path";

    /**
     * Strict allowlist of the frontend return path: a relative organization
     * route, without a host, query, fragment, traversal or encoded segment.
     */
    private static final Pattern RETURN_PATH_PATTERN =
            Pattern.compile("^/o/[a-z0-9][a-z0-9-]{0,62}/admin/settings$");

    /** Installation flows. */
    private final GitInstallationFlowRepository flowRepository;

    /** State generation, hashing and format validation. */
    private final InstallationStateCodec stateCodec;

    /** Non-secret settings, including the state lifetime. */
    private final GitIntegrationProperties properties;

    /** Source of time. */
    private final Clock clock;

    /**
     * Creates a pending flow of one organization with a fresh single-use state.
     * @param organizationId organization that owns the flow
     * @param requestedBy administrator that started the flow
     * @param returnPath validated relative frontend path, or null
     * @return the plain state and its expiration
     */
    @Transactional
    public StartResult start(UUID organizationId, String requestedBy, String returnPath) {
        validateReturnPath(returnPath);
        Instant now = now();
        flowRepository.expirePendingFlows(organizationId, now);
        if (flowRepository.existsByOrganizationIdAndConsumedAtIsNullAndExpiresAtAfter(organizationId, now)) {
            throw new BusinessConflictException(PENDING_FLOW_MESSAGE);
        }
        String state = stateCodec.generate();
        Instant expiresAt = now.plus(properties.getStateTtl());
        try {
            flowRepository.saveAndFlush(GitInstallationFlow.builder()
                    .organizationId(organizationId)
                    .stateHash(stateCodec.hash(state))
                    .requestedBy(requestedBy)
                    .returnPath(normalize(returnPath))
                    .expiresAt(expiresAt)
                    .build());
        } catch (DataIntegrityViolationException concurrentFlow) {
            throw new BusinessConflictException(PENDING_FLOW_MESSAGE, concurrentFlow);
        }
        return new StartResult(state, expiresAt);
    }

    /**
     * Validates the optional return path against the strict frontend allowlist.
     * @param returnPath relative path sent by the browser, may be absent
     */
    public void validateReturnPath(String returnPath) {
        if (StringUtils.hasText(returnPath) && !isValidReturnPath(returnPath)) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, INVALID_RETURN_PATH_MESSAGE);
        }
    }

    /**
     * Tells whether a persisted value is a valid return path.
     * @param returnPath value to validate
     * @return true when it is a strict relative organization route
     */
    public boolean isValidReturnPath(String returnPath) {
        return StringUtils.hasText(returnPath) && RETURN_PATH_PATTERN.matcher(returnPath).matches();
    }

    /**
     * Reads the return path persisted with a known state, without consuming it.
     * @param state plain state from the callback
     * @return the persisted path, or null for a malformed or unknown state
     */
    @Transactional(readOnly = true)
    public String returnPathFor(String state) {
        if (state == null || !stateCodec.isWellFormed(state)) {
            return null;
        }
        return flowRepository.findByStateHash(stateCodec.hash(state))
                .map(GitInstallationFlow::getReturnPath)
                .orElse(null);
    }

    /**
     * Requires a well-formed, pending and unexpired state without consuming it.
     * @param state plain state from the callback
     */
    @Transactional(readOnly = true)
    public void requirePending(String state) {
        String stateHash = stateHash(state);
        assertUsable(find(stateHash), now());
    }

    /**
     * Tells whether this service generated the state. It only reports ownership:
     * it neither consumes nor validates expiry, so a foreign state can be
     * dispatched elsewhere without being rejected as invalid.
     * @param state plain state from the callback
     * @return true when an active flow of this service stores the state hash
     */
    @Transactional(readOnly = true)
    public boolean belongsToThisService(String state) {
        if (state == null || !stateCodec.isWellFormed(state)) {
            return false;
        }
        String stateHash = stateCodec.hash(state);
        return flowRepository.findByStateHash(stateHash).isPresent()
                || flowRepository.existsLegacyStateHash(stateHash);
    }

    /**
     * Binds the installation id to the state before any remote call. A retry
     * with the same id is allowed; a different id is rejected.
     * @param state plain state from the callback
     * @param installationId positive installation id
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void claimVerification(String state, long installationId) {
        requirePositive(installationId);
        String stateHash = stateHash(state);
        assertUsable(find(stateHash), now());
        if (flowRepository.claimVerificationIfPending(stateHash, installationId, now()) == 0) {
            throw invalidState();
        }
    }

    /**
     * Consumes the state atomically and returns the organization and administrator
     * that started it. The tenant of the callback is always this persisted one.
     * @param state plain state from the callback
     * @param installationId verified installation id
     * @return the tenant and actor recorded in the flow
     */
    @Transactional
    public Completion complete(String state, long installationId) {
        requirePositive(installationId);
        String stateHash = stateHash(state);
        Instant now = now();
        GitInstallationFlow flow = find(stateHash);
        assertUsable(flow, now);
        assertSameInstallation(flow, installationId);
        if (flowRepository.consume(stateHash, installationId, now) == 0) {
            throw invalidState();
        }
        return new Completion(flow.getOrganizationId(), flow.getRequestedBy());
    }

    /**
     * Cancels a flow without an installation id, e.g. when the user cancels in GitHub.
     * @param state plain state from the callback
     */
    @Transactional
    public void cancelForCallback(String state) {
        String stateHash = stateHash(state);
        if (flowRepository.cancel(stateHash, now()) == 0) {
            throw invalidState();
        }
    }

    private String normalize(String returnPath) {
        return StringUtils.hasText(returnPath) ? returnPath : null;
    }

    private String stateHash(String state) {
        if (!stateCodec.isWellFormed(state)) {
            throw invalidState();
        }
        return stateCodec.hash(state);
    }

    private GitInstallationFlow find(String stateHash) {
        return flowRepository.findByStateHash(stateHash).orElseThrow(this::invalidState);
    }

    private void assertUsable(GitInstallationFlow flow, Instant now) {
        if (flow.getConsumedAt() != null || !flow.getExpiresAt().isAfter(now)) {
            throw invalidState();
        }
    }

    private void assertSameInstallation(GitInstallationFlow flow, long installationId) {
        Long bound = flow.getVerificationInstallationId();
        if (bound == null || bound != installationId) {
            throw invalidState();
        }
    }

    private void requirePositive(long installationId) {
        if (installationId <= 0) {
            throw new IllegalArgumentException("installation_id must be a positive number");
        }
    }

    private BusinessConflictException invalidState() {
        return new BusinessConflictException(INVALID_STATE_MESSAGE);
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * Plain state and expiration of a new flow.
     * @param state single-use plain state
     * @param expiresAt instant after which the state is rejected
     */
    public record StartResult(String state, Instant expiresAt) {
    }

    /**
     * Organization and administrator recorded in the consumed flow.
     * @param organizationId organization that owns the flow
     * @param requestedBy administrator that started the flow
     */
    public record Completion(UUID organizationId, String requestedBy) {
    }
}
