package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseGitConfigService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.GitInstallationFlowException;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Set;
import java.util.UUID;

/**
 * Anonymous GitHub App setup callback. It never trusts a cohort or actor from
 * the browser: the cohort flow service derives both from the consumed state.
 * The response is always a browser redirect to the cohort settings screen, so a
 * user finishing the GitHub flow never lands on an empty response.
 */
@Controller
@Slf4j
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class CourseCohortGitPublicApiController implements CourseCohortGitPublicApi {

    /** Query value reported after a successful link. */
    private static final String LINKED = "linked";

    /** Query value reported when the provider cancelled the setup. */
    private static final String CANCELLED = "cancelled";

    /** Query value reported when the callback failed. */
    private static final String ERROR = "error";

    /** Safe code used for every failure without a more specific contract code. */
    private static final String GENERIC_ERROR_CODE = "git_installation_failed";

    /** Safe code used when the single-use state is invalid or expired. */
    private static final String INVALID_STATE_CODE = "installation_state_invalid";

    /** Stable codes the callback may expose in the redirect query. */
    private static final Set<String> SAFE_ERROR_CODES = Set.of(
            "installation_id_invalid",
            "installation_not_found_for_app",
            "installation_target_not_organization",
            "github_rate_limited",
            "github_unavailable",
            "github_installation_response_invalid",
            "verification_service_auth_failed",
            INVALID_STATE_CODE,
            GENERIC_ERROR_CODE);

    /** Service that validates the flow and persists the installation. */
    private final CourseGitConfigService courseGitConfigService;

    /** Flow service used to resolve the cohort for a failed callback. */
    private final CohortGitInstallationFlowService installationFlowService;

    /** Optional SPA base URL; blank keeps the Location header relative. */
    private final String webBaseUrl;

    /**
     * Creates the controller.
     *
     * @param service cohort Git configuration service
     * @param flowService single-use installation flow service
     * @param paramWebBaseUrl optional public SPA base URL
     */
    public CourseCohortGitPublicApiController(CourseGitConfigService service,
            CohortGitInstallationFlowService flowService,
            @Value("${app.web-base-url:}") String paramWebBaseUrl) {
        this.courseGitConfigService = service;
        this.installationFlowService = flowService;
        this.webBaseUrl = paramWebBaseUrl;
    }

    /** {@inheritDoc} Redirects to the cohort settings screen without leaking details. */
    @Override
    @ApiResponse(responseCode = "302",
            description = "Browser redirect to the cohort settings screen with the safe result",
            headers = @Header(name = "Location",
                    description = "SPA location carrying git=linked, git=cancelled or git=error with a safe code",
                    schema = @Schema(type = "string")))
    public ResponseEntity<Void> receiveCourseCohortGitInstallationCallback(
            String state, String installationId, String setupAction) {
        UUID flowCohortId = null;
        try {
            flowCohortId = resolveCohortId(state);
            UUID linkedCohortId = courseGitConfigService.completeInstallation(
                    state, installationId, setupAction);
            String result = StringUtils.hasText(installationId) ? LINKED : CANCELLED;
            return redirect(linkedCohortId, result, null);
        } catch (RuntimeException exception) {
            String code = safeErrorCode(exception);
            log.warn("GitHub App installation callback failed (code={}, type={})",
                    code, exception.getClass().getSimpleName());
            return redirect(flowCohortId, ERROR, code);
        }
    }

    private UUID resolveCohortId(String state) {
        try {
            return installationFlowService.requirePending(state).courseCohortId();
        } catch (GitInstallationFlowException invalidState) {
            return null;
        }
    }

    private String safeErrorCode(RuntimeException exception) {
        if (exception instanceof GitHubAppInstallationVerificationException verification) {
            String code = verification.getCode();
            return code != null && SAFE_ERROR_CODES.contains(code) ? code : GENERIC_ERROR_CODE;
        }
        if (exception instanceof ResponseStatusException response
                && response.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()
                && CourseGitConfigService.INVALID_INSTALLATION_STATE_MSG.equals(response.getReason())) {
            return INVALID_STATE_CODE;
        }
        return GENERIC_ERROR_CODE;
    }

    private ResponseEntity<Void> redirect(UUID cohortId, String result, String code) {
        String path = cohortId == null ? "/courses" : "/courses/" + cohortId + "/settings";
        StringBuilder location = new StringBuilder(baseUrl()).append(path)
                .append("?git=").append(result);
        if (code != null) {
            location.append("&code=").append(code);
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(location.toString()))
                .build();
    }

    private String baseUrl() {
        return StringUtils.hasText(webBaseUrl) ? webBaseUrl.trim().replaceAll("/+$", "") : "";
    }
}
