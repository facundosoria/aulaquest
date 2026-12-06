package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Role rules of {@link LlmCalibrationRunController} (@PreAuthorize ADMIN)
 * exercised over HTTP, with the real {@link GlobalExceptionHandler}: a denial is
 * checked as a 403 ErrorApi and the service is never reached. The Gateway filter
 * chain (401 without identity) is covered by GatewaySecurityIntegrationTest and
 * AuthorizationMatrixIntegrationTest.
 */
@SpringJUnitWebConfig(LlmCalibrationRunControllerSecurityTest.TestConfig.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("security")
@DisplayName("LlmCalibrationRunController security")
class LlmCalibrationRunControllerSecurityTest {

    private static final String RUNS_URL = "/api/backoffice/llm/golden-set/runs";

    private static final UUID RUN_ID = UUID.fromString("9b1e2c3a-0000-4000-8000-000000000030");

    private static final String RUN_URL = RUNS_URL + "/" + RUN_ID;

    private static final String ACCESS_DENIED_MESSAGE = "Access denied: insufficient permissions";

    /**
     * Minimal web context: MVC, method security, the controller, a mocked use
     * case and the real exception handler.
     */
    @Configuration
    @EnableWebMvc
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        LlmCalibrationService calibrationService() {
            return Mockito.mock(LlmCalibrationService.class);
        }

        @Bean
        LlmCalibrationRunController llmCalibrationRunController(LlmCalibrationService calibrationService) {
            return new LlmCalibrationRunController(calibrationService);
        }

        @Bean
        GlobalExceptionHandler globalExceptionHandler() {
            return new GlobalExceptionHandler();
        }
    }

    private final MockMvc mockMvc;

    private final LlmCalibrationService calibrationService;

    LlmCalibrationRunControllerSecurityTest(WebApplicationContext webApplicationContext,
            LlmCalibrationService calibrationService) {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(webApplicationContext.getBean(GatewayAuthenticationFilter.class)).build();
        this.calibrationService = calibrationService;
    }

    @BeforeEach
    void resetMock() {
        Mockito.reset(calibrationService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    @Test
    @DisplayName("ADMIN lists the runs")
    void listRuns_adminRole_isAllowed() throws Exception {
        // GIVEN
        when(calibrationService.getRuns(any(PageQueryDto.class))).thenReturn(PageDto.of(List.of(Map.of("k", "v")), 0, 10));

        // WHEN / THEN
        mockMvc.perform(GatewayIdentityTestSupport.asAuthority(get(RUNS_URL), "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ADMIN starts a run")
    void startRun_adminRole_isAllowed() throws Exception {
        // GIVEN
        when(calibrationService.startRun(null)).thenReturn(Map.of("k", "v"));

        // WHEN / THEN
        mockMvc.perform(GatewayIdentityTestSupport.asAuthority(post(RUNS_URL), "ROLE_ADMIN"))
                .andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("ADMIN reads a run")
    void getRun_adminRole_isAllowed() throws Exception {
        // GIVEN
        when(calibrationService.getRun(RUN_ID)).thenReturn(Map.of("k", "v"));

        // WHEN / THEN
        mockMvc.perform(GatewayIdentityTestSupport.asAuthority(get(RUN_URL), "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0} gets 403 ErrorApi and the service is never called")
    @ValueSource(strings = {"ROLE_PROFESSOR", "ROLE_STUDENT", "ROLE_GESTOR", "ROLE_MS"})
    @DisplayName("Any role but ADMIN is denied the list")
    void listRuns_notAdmin_returns403WithErrorApi(String role) throws Exception {
        // GIVEN
        // WHEN / THEN
        expectDenied(GatewayIdentityTestSupport.asAuthority(get(RUNS_URL), role));
    }

    @ParameterizedTest(name = "{0} gets 403 ErrorApi and the service is never called")
    @ValueSource(strings = {"ROLE_PROFESSOR", "ROLE_STUDENT", "ROLE_GESTOR", "ROLE_MS"})
    @DisplayName("Any role but ADMIN is denied the start")
    void startRun_notAdmin_returns403WithErrorApi(String role) throws Exception {
        // GIVEN
        // WHEN / THEN
        expectDenied(GatewayIdentityTestSupport.asAuthority(post(RUNS_URL), role));
    }

    @ParameterizedTest(name = "{0} gets 403 ErrorApi and the service is never called")
    @ValueSource(strings = {"ROLE_PROFESSOR", "ROLE_STUDENT", "ROLE_GESTOR", "ROLE_MS"})
    @DisplayName("Any role but ADMIN is denied the detail")
    void getRun_notAdmin_returns403WithErrorApi(String role) throws Exception {
        // GIVEN
        // WHEN / THEN
        expectDenied(GatewayIdentityTestSupport.asAuthority(get(RUN_URL), role));
    }

    private void expectDenied(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(HttpStatus.FORBIDDEN.value()))
                .andExpect(jsonPath("$.error").value(HttpStatus.FORBIDDEN.getReasonPhrase()))
                .andExpect(jsonPath("$.message").value(ACCESS_DENIED_MESSAGE));
        verifyNoInteractions(calibrationService);
    }

}
