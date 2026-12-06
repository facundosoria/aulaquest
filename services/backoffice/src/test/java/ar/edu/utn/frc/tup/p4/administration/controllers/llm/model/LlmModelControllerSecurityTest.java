package ar.edu.utn.frc.tup.p4.administration.controllers.llm.model;

import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmModelService;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Role rules of {@link LlmModelController} (@PreAuthorize ADMIN) exercised over
 * HTTP: a minimal web context with method security and the real
 * {@link GlobalExceptionHandler}, so a denial is checked as a 403 ErrorApi and
 * not only as a thrown exception. The Gateway filter chain (401 without
 * identity) is covered by GatewaySecurityIntegrationTest.
 */
@SpringJUnitWebConfig(LlmModelControllerSecurityTest.TestConfig.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("security")
@DisplayName("LlmModelController security")
class LlmModelControllerSecurityTest {

    private static final String MODELS_URL = "/api/backoffice/llm/models";

    private static final UUID MODEL_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");

    private static final String VALID_DEPLOY_BODY = "{\"credential_id\":\"" + UUID.randomUUID() + "\","
            + "\"model_name\":\"claude-sonnet\",\"model_version\":\"2026-06\",\"function\":\"EVALUATOR\","
            + "\"temperature\":0.20,\"max_tokens\":800}";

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
        LlmModelService modelService() {
            return Mockito.mock(LlmModelService.class);
        }

        @Bean
        LlmModelController llmModelController(LlmModelService modelService) {
            return new LlmModelController(modelService);
        }

        @Bean
        GlobalExceptionHandler globalExceptionHandler() {
            return new GlobalExceptionHandler();
        }
    }

    private final MockMvc mockMvc;

    private final LlmModelService modelService;

    LlmModelControllerSecurityTest(WebApplicationContext webApplicationContext, LlmModelService modelService) {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(webApplicationContext.getBean(GatewayAuthenticationFilter.class)).build();
        this.modelService = modelService;
    }

    @BeforeEach
    void resetMock() {
        Mockito.reset(modelService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    /**
     * Every endpoint of the controller, named for readable test reports.
     *
     * @return one request builder per endpoint.
     */
    static Stream<Arguments> endpoints() {
        return Stream.of(
                Arguments.of(Named.of("GET /models", get(MODELS_URL))),
                Arguments.of(Named.of("GET /models/active", get(MODELS_URL + "/active"))),
                Arguments.of(Named.of("POST /models", post(MODELS_URL)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_DEPLOY_BODY))),
                Arguments.of(Named.of("POST /models/{id}/activate", post(MODELS_URL + "/{id}/activate", MODEL_ID))),
                Arguments.of(Named.of("DELETE /models/{id}", delete(MODELS_URL + "/{id}", MODEL_ID))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    @DisplayName("ADMIN reaches every endpoint")
    void endpoint_adminRole_isAllowed(MockHttpServletRequestBuilder request) throws Exception {
        // GIVEN
        // WHEN / THEN
        mockMvc.perform(GatewayIdentityTestSupport.asAuthority(request, "ROLE_ADMIN"))
                .andExpect(status().is2xxSuccessful());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    @DisplayName("PROFESSOR gets 403 ErrorApi on every endpoint and the service is never called")
    void endpoint_professorRole_returns403WithErrorApi(MockHttpServletRequestBuilder request) throws Exception {
        // GIVEN
        // WHEN / THEN
        assertForbidden(GatewayIdentityTestSupport.asAuthority(request, "ROLE_PROFESSOR"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    @DisplayName("A service token (MS) gets 403 even holding the parameter read scope")
    void endpoint_serviceRoleWithReadScope_returns403WithErrorApi(MockHttpServletRequestBuilder request)
            throws Exception {
        // GIVEN
        // WHEN / THEN
        assertForbidden(GatewayIdentityTestSupport.asService(request, "llm-service", "READ_PARAMS"));
    }

    private void assertForbidden(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(HttpStatus.FORBIDDEN.value()))
                .andExpect(jsonPath("$.error").value(HttpStatus.FORBIDDEN.getReasonPhrase()))
                .andExpect(jsonPath("$.message").value(ACCESS_DENIED_MESSAGE));
        verifyNoInteractions(modelService);
    }

}
