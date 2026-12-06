package ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.ActiveModelCalibrationDto;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmActiveCalibrationService;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Role rules of {@link LlmActiveCalibrationController} (@PreAuthorize ADMIN)
 * exercised over HTTP with the real {@link GlobalExceptionHandler}: a denial
 * is a 403 ErrorApi and the service is never reached. The 401 without
 * identity is covered by AuthorizationMatrixIntegrationTest.
 */
@SpringJUnitWebConfig(LlmActiveCalibrationControllerSecurityTest.TestConfig.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("security")
@DisplayName("LlmActiveCalibrationController security")
class LlmActiveCalibrationControllerSecurityTest {

    private static final String URL = "/api/backoffice/llm/models/active/calibration";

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
        LlmActiveCalibrationService activeCalibrationService() {
            return Mockito.mock(LlmActiveCalibrationService.class);
        }

        @Bean
        LlmActiveCalibrationController llmActiveCalibrationController(LlmActiveCalibrationService service) {
            return new LlmActiveCalibrationController(service);
        }

        @Bean
        GlobalExceptionHandler globalExceptionHandler() {
            return new GlobalExceptionHandler();
        }
    }

    private final MockMvc mockMvc;

    private final LlmActiveCalibrationService activeCalibrationService;

    LlmActiveCalibrationControllerSecurityTest(WebApplicationContext webApplicationContext,
            LlmActiveCalibrationService activeCalibrationService) {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(webApplicationContext.getBean(GatewayAuthenticationFilter.class)).build();
        this.activeCalibrationService = activeCalibrationService;
    }

    @BeforeEach
    void resetMock() {
        Mockito.reset(activeCalibrationService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    @Test
    @DisplayName("ADMIN reads the calibration of the active model")
    void getActiveModelCalibration_adminRole_isAllowed() throws Exception {
        // GIVEN
        when(activeCalibrationService.getActiveModelCalibration())
                .thenReturn(Optional.of(ActiveModelCalibrationDto.builder().modelId("claude-sonnet").build()));

        // WHEN / THEN
        mockMvc.perform(GatewayIdentityTestSupport.asAuthority(get(URL), "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model_id").value("claude-sonnet"));
    }

    @ParameterizedTest(name = "{0} gets 403 ErrorApi and the service is never called")
    @ValueSource(strings = {"ROLE_PROFESSOR", "ROLE_STUDENT", "ROLE_GESTOR", "ROLE_MS"})
    @DisplayName("Any role but ADMIN is denied")
    void getActiveModelCalibration_notAdmin_returns403WithErrorApi(String role) throws Exception {
        // GIVEN
        // WHEN / THEN
        mockMvc.perform(GatewayIdentityTestSupport.asAuthority(get(URL), role))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(HttpStatus.FORBIDDEN.value()))
                .andExpect(jsonPath("$.error").value(HttpStatus.FORBIDDEN.getReasonPhrase()))
                .andExpect(jsonPath("$.message").value(ACCESS_DENIED_MESSAGE));
        verifyNoInteractions(activeCalibrationService);
    }

}
