package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationAdapter;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationException;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerifier;
import ar.edu.utn.frc.tup.p4.configs.GitProviderProperties;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortGitConfigResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortGitInstallationStartResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.VerifiedGitHubAppInstallationDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseIntegration;
import ar.edu.utn.frc.tup.p4.mappers.CourseGitConfigMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseIntegrationRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.Completion;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.PendingFlow;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.StartResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * Service managing Git configuration and provider integrations for Course Cohorts.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseGitConfigService {

    /** Default provider type for Git integrations. */
    public static final String DEFAULT_PROVIDER_TYPE = "GITHUB";

    /** Error message when a cohort is not found or inactive. */
    public static final String COHORT_NOT_FOUND_MSG = "Course Cohort not found";

    /** Error message when Git configuration is missing for a cohort. */
    public static final String GIT_NOT_CONFIGURED_MSG = "Git configuration is not configured for this cohort";

    /** Error message for a state that cannot be safely completed. */
    public static final String INVALID_INSTALLATION_STATE_MSG = "Invalid or expired installation state";

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Persistence repository for Course Integration entities. */
    private final CourseIntegrationRepository courseIntegrationRepository;

    /** Configuration properties for external Git providers. */
    private final GitProviderProperties gitProviderProperties;

    /** Mapper to transform entity to API response DTO. */
    private final CourseGitConfigMapper courseGitConfigMapper;

    /** Single-use flow that binds the callback to its cohort and actor. */
    private final CohortGitInstallationFlowService installationFlowService;

    /** Protocol adapter that builds and parses the GitHub App setup URL. */
    private final GitHubAppInstallationAdapter installationAdapter;

    /** Single source of truth for cohort write authorization. */
    private final CohortMembershipResolver membershipResolver;

    /** Verifies an installation against the owner of the GitHub App. */
    private final GitHubAppInstallationVerifier installationVerifier;

    /** Transaction manager delimiting the verified callback write. */
    private final PlatformTransactionManager transactionManager;

    /**
     * Retrieves the active Git configuration for a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return Git configuration response DTO without exposing secrets
     */
    @Transactional(readOnly = true)
    public CourseCohortGitConfigResponseDto getGitConfig(UUID courseCohortId) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(courseCohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, COHORT_NOT_FOUND_MSG));

        CourseIntegration integration = courseIntegrationRepository
                .findByCourseCohortIdAndProviderTypeAndActiveTrue(courseCohortId, DEFAULT_PROVIDER_TYPE)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT, GIT_NOT_CONFIGURED_MSG));

        if (!StringUtils.hasText(integration.getOrganizationName())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, GIT_NOT_CONFIGURED_MSG);
        }

        String apiBaseUrl = gitProviderProperties.resolveApiBaseUrl(integration.getProviderType());
        return courseGitConfigMapper.toDto(cohort, integration, apiBaseUrl);
    }

    /**
     * Creates or associates an initial Git organization when creating a cohort.
     *
     * @param cohort newly created cohort
     * @param organizationName optional organization name
     * @param actingUserId identifier of the user creating the cohort
     */
    @Transactional
    public void setGitIntegrationOnCreation(CourseCohort cohort, String organizationName, UUID actingUserId) {
        if (!StringUtils.hasText(organizationName)) {
            return;
        }
        CourseIntegration integration = new CourseIntegration(
                cohort,
                DEFAULT_PROVIDER_TYPE,
                organizationName.trim(),
                actingUserId
        );
        courseIntegrationRepository.save(integration);
    }

    /**
     * Updates or deactivates the Git organization for an existing cohort.
     *
     * @param cohort target cohort
     * @param organizationName new name, empty text to clear, or null if omitted
     * @param actingUserId identifier of the user modifying the cohort
     */
    @Transactional
    public void configureGitIntegration(CourseCohort cohort, String organizationName, UUID actingUserId) {
        if (organizationName == null) {
            return;
        }
        Optional<CourseIntegration> existingOpt = courseIntegrationRepository
                .findByCourseCohortIdAndProviderTypeAndActiveTrue(cohort.getId(), DEFAULT_PROVIDER_TYPE);

        if (organizationName.isBlank()) {
            existingOpt.ifPresent(integration -> {
                integration.setActive(false);
                integration.setLastUpdatedUser(actingUserId);
                integration.setLastUpdatedDatetime(LocalDateTime.now());
                courseIntegrationRepository.save(integration);
            });
            return;
        }

        String trimmedOrg = organizationName.trim();
        if (existingOpt.isPresent()) {
            CourseIntegration integration = existingOpt.get();
            integration.setOrganizationName(trimmedOrg);
            integration.setLastUpdatedUser(actingUserId);
            integration.setLastUpdatedDatetime(LocalDateTime.now());
            courseIntegrationRepository.save(integration);
        } else {
            CourseIntegration integration = new CourseIntegration(
                    cohort,
                    DEFAULT_PROVIDER_TYPE,
                    trimmedOrg,
                    actingUserId
            );
            courseIntegrationRepository.save(integration);
        }
    }

    /**
     * Starts an authenticated GitHub App installation for a cohort. Only a
     * manager or a professor with write access can start it. No previous Git
     * integration or manually entered organization is required: the canonical
     * organization is only persisted after the callback is verified.
     *
     * @param courseCohortId target cohort
     * @param actingUserId authenticated user starting the flow
     * @return flow identifier, provider redirect URL and state expiry
     */
    @Transactional
    public CourseCohortGitInstallationStartResponseDto startInstallation(UUID courseCohortId, UUID actingUserId) {
        if (courseCohortId == null || actingUserId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Course Cohort and actor are required");
        }
        CohortMembership membership = membershipResolver.getMembership(courseCohortId);
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
        if (membership.getCohortStatus() == CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "An archived Course Cohort cannot be edited");
        }

        StartResult started;
        try {
            started = installationFlowService.start(courseCohortId, actingUserId);
        } catch (GitInstallationFlowException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage(), exception);
        }
        String redirectUrl;
        try {
            redirectUrl = installationAdapter.buildInstallationUrl(started.state());
        } catch (GitHubAppInstallationException exception) {
            throw new ResponseStatusException(exception.getStatus(), exception.getMessage(), exception);
        }
        return new CourseCohortGitInstallationStartResponseDto()
                .flowId(started.flowId())
                .redirectUrl(redirectUrl)
                .expiresAt(started.expiresAt().atOffset(ZoneOffset.UTC));
    }

    /**
     * Completes the public GitHub App callback. The cohort and actor come only
     * from the single-use flow, never from callback parameters. The state is
     * validated before the privileged remote call, the remote call happens
     * outside any database transaction, and only a verified canonical
     * organization and installation id are persisted. Consuming the flow and
     * writing the integration share one deliberate transaction, so a failure
     * never leaves a partial integration. A retryable verification failure
     * leaves the flow pending for a deliberate retry of the bound ID. A terminal
     * rejection attempts cancellation; the durable binding blocks any different
     * ID even if that cancellation cannot persist. A missing
     * installation id means the provider cancelled the setup, so the valid
     * pending flow is cancelled and can never be reused.
     *
     * @param state raw single-use state returned by start
     * @param installationId raw installation identifier from GitHub
     * @param setupAction raw setup action from GitHub, informational only
     * @return cohort bound to the flow when it could be resolved, otherwise {@code null}
     */
    @SuppressWarnings("PMD.PreserveStackTrace")
    public UUID completeInstallation(String state, String installationId, String setupAction) {
        Optional<GitHubAppInstallationAdapter.Callback> parsed;
        try {
            parsed = installationAdapter.parseCallback(installationId, setupAction);
        } catch (GitHubAppInstallationException exception) {
            if (exception.getReason() == GitHubAppInstallationException.Reason.INVALID_INSTALLATION_ID) {
                cancelTerminalInstallationFlow(state);
                throw new GitHubAppInstallationVerificationException(HttpStatus.BAD_REQUEST,
                        "installation_id_invalid",
                        "installation_id debe ser un numero positivo", false);
            }
            throw new ResponseStatusException(exception.getStatus(), exception.getMessage(), exception);
        }
        if (parsed.isEmpty()) {
            return cancelInstallationFlowFromCallback(state);
        }
        GitHubAppInstallationAdapter.Callback callback = parsed.get();

        PendingFlow pending;
        try {
            pending = installationFlowService.requirePending(state);
        } catch (GitInstallationFlowException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_INSTALLATION_STATE_MSG, exception);
        }
        if (!DEFAULT_PROVIDER_TYPE.equalsIgnoreCase(pending.providerType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_INSTALLATION_STATE_MSG);
        }

        try {
            installationFlowService.claimVerification(state, callback.installationId());
        } catch (GitInstallationFlowException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_INSTALLATION_STATE_MSG, exception);
        }

        VerifiedGitHubAppInstallationDto verified;
        try {
            UUID organizationId = courseCohortRepository
                    .findUnscopedOrganizationIdByIdAndActiveTrue(pending.courseCohortId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, COHORT_NOT_FOUND_MSG));
            verified = installationVerifier.verify(callback.installationId(), organizationId);
        } catch (GitHubAppInstallationVerificationException exception) {
            if (!exception.isRetryable()) {
                cancelTerminalInstallationFlow(state);
            }
            throw exception;
        }
        validateVerifiedInstallation(verified, callback.installationId());

        try {
            return new TransactionTemplate(transactionManager).execute(status ->
                    persistVerifiedInstallation(state, verified));
        } catch (GitInstallationFlowException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_INSTALLATION_STATE_MSG, exception);
        }
    }

    private UUID persistVerifiedInstallation(String state, VerifiedGitHubAppInstallationDto verified) {
        Completion completion = installationFlowService.complete(
                state, Long.toString(verified.installationId()));
        if (!DEFAULT_PROVIDER_TYPE.equalsIgnoreCase(completion.providerType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_INSTALLATION_STATE_MSG);
        }

        // The public callback derives the cohort from the verified single-use flow.
        CourseCohort cohort = courseCohortRepository.findUnscopedByIdAndActiveTrue(completion.courseCohortId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, COHORT_NOT_FOUND_MSG));
        if (cohort.getStatus() == CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "An archived Course Cohort cannot be edited");
        }

        String organization = verified.organization().trim();
        CourseIntegration integration = courseIntegrationRepository
                .findByCourseCohortIdAndProviderTypeAndActiveTrue(
                        completion.courseCohortId(), DEFAULT_PROVIDER_TYPE)
                .orElse(null);
        if (integration == null) {
            integration = new CourseIntegration(
                    cohort, DEFAULT_PROVIDER_TYPE, organization, completion.actorUserId());
        } else {
            integration.setOrganizationName(organization);
            integration.setActive(true);
            integration.setLastUpdatedUser(completion.actorUserId());
            integration.setLastUpdatedDatetime(LocalDateTime.now());
        }
        integration.setInstallationId(Long.toString(verified.installationId()));
        courseIntegrationRepository.save(integration);
        return completion.courseCohortId();
    }

    private void validateVerifiedInstallation(VerifiedGitHubAppInstallationDto verified, long requestedId) {
        boolean valid = verified != null
                && verified.installationId() != null
                && verified.installationId() == requestedId
                && StringUtils.hasText(verified.organization())
                && verified.organization().trim().length() <= CourseIntegration.MAX_ORGANIZATION_NAME_LENGTH
                && "Organization".equals(verified.targetType());
        if (!valid) {
            throw new GitHubAppInstallationVerificationException(HttpStatus.BAD_GATEWAY,
                    "github_installation_response_invalid",
                    "La verificacion de la instalacion devolvio datos invalidos", true);
        }
    }

    @SuppressWarnings("PMD.EmptyCatchBlock")
    private void cancelTerminalInstallationFlow(String state) {
        try {
            installationFlowService.cancelForCallback(state);
        } catch (GitInstallationFlowException alreadySettled) {
            // A concurrent callback already settled the flow; never mask the
            // verified rejection or turn it into a success.
        } catch (DataAccessException persistenceFailure) {
            log.warn("Installation flow cancellation failed: {}", persistenceFailure.getClass().getSimpleName());
        }
    }

    private UUID cancelInstallationFlowFromCallback(String state) {
        PendingFlow pending;
        try {
            pending = installationFlowService.requirePending(state);
            installationFlowService.cancelForCallback(state);
        } catch (GitInstallationFlowException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, INVALID_INSTALLATION_STATE_MSG, exception);
        }
        return pending == null ? null : pending.courseCohortId();
    }
}
