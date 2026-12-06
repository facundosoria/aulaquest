package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.ResolvedGitIntegrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.StartInstallationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationIdempotency;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationIdempotencyId;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationStatus;
import ar.edu.utn.frc.tup.p4.administration.entities.GitProvider;
import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationAlreadyLinkedException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.administration.mappers.GitIntegrationMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitIntegrationIdempotencyRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitIntegrationRepository;
import ar.edu.utn.frc.tup.p4.administration.services.GitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.administration.services.GitIntegrationService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.GitIntegrationAuditor;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.GitIntegrationProperties;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Organization Git integration: installation flow, callback, switch and M2M
 * resolution. The browser supplied installation id is verified through Practical
 * Challenges before it is persisted; the tenant always comes from the trusted
 * Gateway context or from the persisted flow, never from the callback body.
 */
@Service
@RequiredArgsConstructor
// The steps of the flow share the tenant check and the error codes.
@SuppressWarnings("PMD.GodClass")
public class GitIntegrationServiceImpl implements GitIntegrationService {

    /** Time to live of an Idempotency-Key. */
    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

    /** Digits of a GitHub installation id; the upper bound keeps it inside a long. */
    private static final Pattern INSTALLATION_ID_PATTERN = Pattern.compile("\\d{1,18}");

    /** Only this target type can configure an organization based installation. */
    private static final String ORGANIZATION_TARGET = "Organization";

    /** Stable code for a malformed installation id. */
    private static final String CODE_INVALID_ID = "installation_id_invalid";

    /** Stable code for a malformed verification response. */
    private static final String CODE_RESPONSE_INVALID = "github_installation_response_invalid";

    /** Logger; it never receives a state, an installation id or a raw body. */
    private static final Logger LOG = LoggerFactory.getLogger(GitIntegrationServiceImpl.class);

    /** Transactional lifecycle of the installation state. */
    private final GitInstallationFlowService flowService;

    /** Consolidated integrations. */
    private final GitIntegrationRepository integrationRepository;

    /** Idempotency keys of the switch. */
    private final GitIntegrationIdempotencyRepository idempotencyRepository;

    /** State hashing for the switch Idempotency-Key. */
    private final InstallationStateCodec stateCodec;

    /** Mapping of the integration views. */
    private final GitIntegrationMapper mapper;

    /** Verification through Practical Challenges. */
    private final GitInstallationVerifier verifier;

    /** Non-secret settings. */
    private final GitIntegrationProperties properties;

    /** Transaction manager for the atomic consume plus persist. */
    private final PlatformTransactionManager transactionManager;

    /** Source of time. */
    private final Clock clock;

    /** Successful changes recorded inside their existing transaction. */
    private final GitIntegrationAuditor auditor;

    /**
     * Starts a pending flow and builds the GitHub authorization URL.
     * {@inheritDoc}
     */
    @Override
    public StartInstallationResponseDto startInstallation(UUID organizationId, String actorId, String returnPath) {
        flowService.validateReturnPath(returnPath);
        if (!StringUtils.hasText(properties.getAppSlug())) {
            throw new BackofficeException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The GitHub App is not configured for this environment");
        }
        GitInstallationFlowService.StartResult result = flowService.start(organizationId, actorId, returnPath);
        return StartInstallationResponseDto.builder()
                .authorizationUrl(buildAuthorizationUrl(result.state()))
                .expiresAt(result.expiresAt())
                .build();
    }

    /**
     * Consumes the state atomically without an installation id.
     * {@inheritDoc}
     */
    @Override
    public void cancelInstallation(String state) {
        flowService.cancelForCallback(state);
    }

    /**
     * Verifies the installation, then consumes the state and persists the link in
     * one transaction. The remote call runs outside the transaction, so a slow
     * verifier does not hold a database connection or a row lock.
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void completeInstallation(String installationId, String state) {
        flowService.requirePending(state);
        long parsedInstallationId = parseInstallationId(installationId, state);
        flowService.claimVerification(state, parsedInstallationId);
        VerifiedGitInstallationDto verified = verify(parsedInstallationId, state);
        validateVerified(verified, parsedInstallationId);
        try {
            new TransactionTemplate(transactionManager).execute(status -> {
                GitInstallationFlowService.Completion completion = flowService.complete(state, parsedInstallationId);
                persistVerified(verified, completion.organizationId(), completion.requestedBy());
                return null;
            });
        } catch (BusinessConflictException conflict) {
            cancelTerminalInstallationFlow(state);
            throw conflict;
        } catch (DataIntegrityViolationException failure) {
            if (!isInstallationUniquenessViolation(failure)) {
                throw failure;
            }
            cancelTerminalInstallationFlow(state);
            throw new GitInstallationAlreadyLinkedException(failure);
        }
    }

    /**
     * Reads the administrative view of the integration.
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public GitIntegrationResponseDto find(UUID organizationId) {
        return mapper.toResponse(loadIntegration(organizationId));
    }

    /**
     * Changes only the switch. The Idempotency-Key is checked against the hash of the
     * request, so the same key with another body is a conflict.
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public GitIntegrationResponseDto updateEnabled(UUID organizationId, boolean enabled, String idempotencyKey,
                                                   String actorId) {
        if (!StringUtils.hasText(idempotencyKey) || idempotencyKey.length() > GitIntegrationIdempotency.ID_MAX_LENGTH) {
            throw new IllegalArgumentException("Idempotency-Key is missing or too long");
        }
        Instant now = now();
        String requestHash = stateCodec.hash("enabled=" + enabled);
        GitIntegrationIdempotencyId id = new GitIntegrationIdempotencyId(organizationId, idempotencyKey);
        GitIntegrationIdempotency cached = idempotencyRepository.findById(id)
                .filter(entry -> entry.getCreatedAt().plus(IDEMPOTENCY_TTL).isAfter(now))
                .orElse(null);
        if (cached != null) {
            if (!cached.getRequestHash().equals(requestHash)) {
                throw new BusinessConflictException("The Idempotency-Key was already used with a different request");
            }
            // The key identifies the operation: a replay answers with the current state.
            return mapper.toResponse(loadIntegration(organizationId));
        }
        GitIntegration integration = loadIntegration(organizationId);
        if (enabled && integration.getStatus() != GitIntegrationStatus.ACTIVE) {
            throw new BusinessConflictException("The integration is not ACTIVE, so it cannot be enabled");
        }
        if (integration.isEnabled() != enabled) {
            boolean enabledBefore = integration.isEnabled();
            integration.setEnabled(enabled);
            integration.setUpdatedBy(actorId);
            integration.setUpdatedAt(now);
            integration = integrationRepository.saveAndFlush(integration);
            auditor.enabledChanged(integration, enabledBefore);
        }
        GitIntegrationResponseDto response = mapper.toResponse(integration);
        idempotencyRepository.save(GitIntegrationIdempotency.builder()
                .organizationId(organizationId)
                .id(idempotencyKey)
                .requestHash(requestHash)
                .createdAt(now)
                .build());
        return response;
    }

    /**
     * Resolves the technical view for Practicos, only when ACTIVE and enabled.
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public ResolvedGitIntegrationDto resolve(UUID organizationId) {
        GitIntegration integration = loadIntegration(organizationId);
        if (integration.getStatus() != GitIntegrationStatus.ACTIVE || !integration.isEnabled()) {
            throw new BusinessConflictException("The organization Git integration is not ready to operate");
        }
        return mapper.toResolved(integration);
    }

    private VerifiedGitInstallationDto verify(long installationId, String state) {
        try {
            return verifier.verify(installationId);
        } catch (GitInstallationVerificationException failure) {
            if (!failure.isRetryable()) {
                cancelTerminalInstallationFlow(state);
            }
            throw failure;
        }
    }

    private void validateVerified(VerifiedGitInstallationDto verified, long expectedInstallationId) {
        boolean valid = verified != null
                && verified.getInstallationId() != null
                && verified.getInstallationId() == expectedInstallationId
                && StringUtils.hasText(verified.getOrganization())
                && verified.getOrganization().trim().length() <= GitIntegration.ORGANIZATION_MAX_LENGTH
                && ORGANIZATION_TARGET.equals(verified.getTargetType());
        if (!valid) {
            throw new GitInstallationVerificationException(HttpStatus.BAD_GATEWAY, CODE_RESPONSE_INVALID,
                    "The installation verification response is not valid.", true);
        }
    }

    private void persistVerified(VerifiedGitInstallationDto verified, UUID organizationId, String actorId) {
        integrationRepository.findByInstallationId(verified.getInstallationId())
                .filter(existing -> !organizationId.equals(existing.getOrganizationId()))
                .ifPresent(existing -> {
                    throw new GitInstallationAlreadyLinkedException();
                });
        Instant now = now();
        Optional<GitIntegration> existing = integrationRepository.findByOrganizationId(organizationId);
        Map<String, Object> before = existing.map(GitIntegrationAuditor::installationSnapshot).orElse(null);
        GitIntegration integration = existing.orElseGet(() -> newIntegration(organizationId, actorId, now));
        mapper.applyVerifiedInstallation(integration, verified);
        integration.setOrganization(verified.getOrganization().trim());
        integration.setProvider(GitProvider.GITHUB);
        integration.setApiBaseUrl(properties.getApiBaseUrl());
        integration.setStatus(GitIntegrationStatus.ACTIVE);
        integration.setUpdatedBy(actorId);
        integration.setUpdatedAt(now);
        integrationRepository.saveAndFlush(integration);
        auditor.installationCompleted(integration, before, actorId);
    }

    private GitIntegration loadIntegration(UUID organizationId) {
        return integrationRepository.findByOrganizationId(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("The organization Git integration is not configured"));
    }

    private GitIntegration newIntegration(UUID organizationId, String actorId, Instant now) {
        return GitIntegration.builder()
                .organizationId(organizationId)
                .enabled(true)
                .createdBy(actorId)
                .createdAt(now)
                .build();
    }

    private long parseInstallationId(String installationId, String state) {
        if (installationId != null && INSTALLATION_ID_PATTERN.matcher(installationId).matches()) {
            long parsed = Long.parseLong(installationId);
            if (parsed > 0) {
                return parsed;
            }
        }
        cancelTerminalInstallationFlow(state);
        throw new GitInstallationVerificationException(HttpStatus.BAD_REQUEST, CODE_INVALID_ID,
                "installation_id must be a positive number", false);
    }

    private void cancelTerminalInstallationFlow(String state) {
        try {
            flowService.cancelForCallback(state);
        } catch (BusinessConflictException alreadySettled) {
            LOG.debug("The installation flow was already settled");
        } catch (DataAccessException | TransactionException persistenceFailure) {
            LOG.warn("Could not cancel the installation flow: {}", persistenceFailure.getClass().getSimpleName());
        }
    }

    private boolean isInstallationUniquenessViolation(DataIntegrityViolationException failure) {
        Throwable cause = failure;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException constraintFailure) {
                return "uq_git_integration_installation_id".equals(constraintFailure.getConstraintName());
            }
            cause = cause.getCause();
        }
        return false;
    }

    private String buildAuthorizationUrl(String state) {
        return UriComponentsBuilder.fromUriString(properties.getInstallBaseUrl())
                .pathSegment("apps", properties.getAppSlug(), "installations", "new")
                .queryParam("state", state)
                .build()
                .toUriString();
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }
}
