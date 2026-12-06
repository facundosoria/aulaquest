package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.IssuedPairingCode;
import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.EnvironmentNotEligibleException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PairingCodeController.class, properties = "app.assessment.desktop.image-ref="
        + PairingCodeControllerTest.IMAGE_REF)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        LaunchCommandFactory.class, AuthzConfiguration.class, LaunchRuntimeRegistry.class,
        ContainerLaunchRuntimeProfile.class, MicroVmLaunchRuntimeProfile.class,
        VmInstallCommandFactory.class})
class PairingCodeControllerTest {

    static final String IMAGE_REF = "registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    private static final String URL = "/api/practical-challenge/assessment/attempts/" + ATTEMPT_ID + "/pairing-codes";

    private static final String ERROR_PREFIX = "https://tpi.utn.frc/errors/";

    private static final Instant EXPIRES_AT = Instant.parse("2026-10-03T12:05:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PairingCodeService service;

    /**
     * Boot 4's web slice has no security wiring: this brings it in so the
     * gateway filter and the method security run for real.
     */
    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties({DesktopAppProperties.class, VmReleaseProperties.class})
    static class WebSecuritySliceConfig {
    }

    private static HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    @Test
    void issuesACodeForAnOwnAttempt() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenReturn(new IssuedPairingCode("7KQ2-M9XP", EXPIRES_AT,
                "tpi-assessment://pair?code=7KQ2-M9XP"));

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.code").value("7KQ2-M9XP"))
                .andExpect(jsonPath("$.expires_at").value("2026-10-03T12:05:00Z"))
                .andExpect(jsonPath("$.launch_uri").value("tpi-assessment://pair?code=7KQ2-M9XP"))
                .andExpect(jsonPath("$.desktop_image_ref").value(IMAGE_REF))
                .andExpect(jsonPath("$.windows_launch_command").doesNotExist())
                .andExpect(jsonPath("$.unix_launch_command").doesNotExist());
    }

    @Test
    void theMicroVmRuntimeGetsTheLinkAloneAndTheContainerFieldsStayOut() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenReturn(new IssuedPairingCode("7KQ2-M9XP", EXPIRES_AT,
                "tpi-assessment://pair?code=7KQ2-M9XP"));

        mockMvc.perform(post(URL).param("runtime", "vm").headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("7KQ2-M9XP"))
                .andExpect(jsonPath("$.launch_uri").value("tpi-assessment-vm://pair?code=7KQ2-M9XP"))
                .andExpect(jsonPath("$.desktop_image_ref").doesNotExist())
                .andExpect(jsonPath("$.windows_launch_command").doesNotExist())
                .andExpect(jsonPath("$.unix_launch_command").doesNotExist());
    }

    @Test
    void anUnknownRuntimeKeepsTheContainerAnswer() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenReturn(new IssuedPairingCode("7KQ2-M9XP", EXPIRES_AT,
                "tpi-assessment://pair?code=7KQ2-M9XP"));

        mockMvc.perform(post(URL).param("runtime", "something-else").headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.desktop_image_ref").value(IMAGE_REF));
    }

    @Test
    void aForeignOrUnknownAttemptIsAccessDenied() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenThrow(new AssessmentAccessDeniedException());

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "access-denied"));
    }

    @Test
    void aSubmittedOrExpiredAttemptIsNotActive() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenThrow(new AttemptNotActiveException());

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "attempt-not-active"));
    }

    @Test
    void anIneligibleEnvironmentIsRefused() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenThrow(new EnvironmentNotEligibleException());

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "environment-not-eligible"));
    }

    @Test
    void tooManyCodesAnswerRateLimitedWithRetryAfter() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenThrow(new PairingCodeRateLimitedException(120));

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "120"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE))
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "rate-limited"))
                .andExpect(jsonPath("$.retry_after_seconds").value(120));
    }

    @Test
    void aMissingPepperAnswersServiceUnavailable() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenThrow(new PairingPepperNotConfiguredException());

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "assessment-not-configured"));
    }

    @Test
    void aRuleThatIsNotImplementedYetAnswersServiceUnavailable() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID))
                .thenThrow(new AssessmentUnavailableException("the attempt deadline (T03)"));

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "assessment-not-configured"));
    }

    @Test
    void collidingConcurrentRequestsAnswerAConflictTheCallerCanRetry() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenThrow(new PairingCodeIssueConflictException());

        mockMvc.perform(post(URL).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "pairing-code-conflict"));
    }

    @Test
    void anInvalidCodeMapsToPairingCodeInvalid() {
        var response = new SessionExceptionHandler().pairingCodeInvalid(new PairingCodeInvalidException());

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getBody().getType())
                .isEqualTo(ERROR_PREFIX + "pairing-code-invalid");
    }

    @Test
    void aCallerThatIsNotAStudentIsAccessDenied() throws Exception {
        mockMvc.perform(post(URL).headers(user("20000000-0000-4000-8000-000000000006", "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "access-denied"));

        verifyNoInteractions(service);
    }

    @Test
    void anAnonymousCallerIsUnauthenticated() throws Exception {
        mockMvc.perform(post(URL).header(IdentityHeaders.ORGANIZATION_ID,
                        "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }
}
