package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeTypeAvailabilityResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalRefactoringEvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyCatalogResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyEvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.services.TechnologySelectionResolver;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Role gate and wire naming contract of the technology catalog endpoint. */
@WebMvcTest(PracticalTechnologyCatalogController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EngineExceptionHandler.class, PracticalChallengeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class})
class PracticalTechnologyCatalogControllerTest {

    private static final String PATH = "/api/practical-challenge/technology-catalog";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PracticalTechnologyCatalogService service;

    @MockitoBean
    private TechnologySelectionResolver resolver;

    /** Boot 4 web slice has no security wiring; bring it in so the gateway filter runs. */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private static HttpHeaders user(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "20000000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private void catalog() {
        when(service.catalog()).thenReturn(new PracticalTechnologyCatalogResponse(1, List.of(
                new PracticalTechnologyResponse("java", "1.0", "java", null, "java",
                        List.of("PROFESSOR", "STUDENT"), List.of("BACKEND"), List.of("CODE"), true, null,
                        "JAVA", "Java", List.of("java"), "Main.java", List.of("none", "angular"),
                        new PracticalTechnologyEvaluationResponse(List.of("correctness", "style"),
                                List.of("NAMING"), List.of("NAMING"),
                                new PracticalRefactoringEvaluationResponse(
                                        List.of("correctness", "complexity", "style"),
                                        List.of("NAMING"), List.of("NAMING"))),
                        List.of(new PracticalChallengeTypeAvailabilityResponse("ALGORITHMS_WITH_AUTOMATIC_TESTS", "none",
                                true, null),
                                new PracticalChallengeTypeAvailabilityResponse("ALGORITHMS_WITH_AUTOMATIC_TESTS",
                                        "angular", false, "Angular base template is not configured for this challenge type"))),
                new PracticalTechnologyResponse("sql-query", "1.0", "sql", null, "sql-query",
                        List.of("PROFESSOR"), List.of("BACKEND"), List.of("SQL_QUERY"), false, "disabled",
                        "SQL", "SQL", List.of(), null, List.of(), null, List.of()))));
    }

    @Test
    void returnsVersionIdentityAndSnakeCaseAvailabilityFields() throws Exception {
        catalog();

        mockMvc.perform(get(PATH).headers(user("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog_version").value(1))
                .andExpect(jsonPath("$.technologies[1].execution_roles[0]").value("BACKEND"))
                .andExpect(jsonPath("$.technologies[1].availability_reason").value("disabled"));
    }

    @Test
    void carriesTheAuthoringMetadataWithSnakeCaseNames() throws Exception {
        catalog();

        mockMvc.perform(get(PATH).headers(user("PROFESSOR")))
                .andExpect(jsonPath("$.technologies[0].language").value("JAVA"))
                .andExpect(jsonPath("$.technologies[0].display_name").value("Java"))
                .andExpect(jsonPath("$.technologies[0].extensions[0]").value("java"))
                .andExpect(jsonPath("$.technologies[0].default_file").value("Main.java"))
                .andExpect(jsonPath("$.technologies[0].available_frontend_kinds[1]").value("angular"))
                .andExpect(jsonPath("$.technologies[0].evaluation.applicable_dimensions[1]").value("style"))
                .andExpect(jsonPath("$.technologies[0].evaluation.available_style_checks[0]").value("NAMING"))
                .andExpect(jsonPath("$.technologies[0].evaluation.default_style_checks[0]").value("NAMING"))
                .andExpect(jsonPath("$.technologies[0].evaluation.refactoring.applicable_dimensions[1]")
                        .value("complexity"))
                .andExpect(jsonPath("$.technologies[0].evaluation.refactoring.available_style_checks[0]")
                        .value("NAMING"))
                .andExpect(jsonPath("$.technologies[0].evaluation.refactoring.default_style_checks[0]")
                        .value("NAMING"))
                .andExpect(jsonPath("$.technologies[1].evaluation").isEmpty());
    }

    @Test
    void carriesPerChallengeTypeAvailabilityWithSnakeCaseNames() throws Exception {
        catalog();

        mockMvc.perform(get(PATH).headers(user("PROFESSOR")))
                .andExpect(jsonPath("$.technologies[0].challenge_types[0].challenge_type")
                        .value("ALGORITHMS_WITH_AUTOMATIC_TESTS"))
                .andExpect(jsonPath("$.technologies[0].challenge_types[0].frontend_kind").value("none"))
                .andExpect(jsonPath("$.technologies[0].challenge_types[0].available").value(true))
                .andExpect(jsonPath("$.technologies[0].challenge_types[0].availability_reason").isEmpty())
                .andExpect(jsonPath("$.technologies[0].challenge_types[1].frontend_kind").value("angular"))
                .andExpect(jsonPath("$.technologies[0].challenge_types[1].available").value(false))
                .andExpect(jsonPath("$.technologies[0].challenge_types[1].availability_reason").isNotEmpty())
                .andExpect(jsonPath("$.technologies[1].challenge_types").isEmpty());
    }

    @Test
    void aStudentReadsTheCatalogToo() throws Exception {
        catalog();

        mockMvc.perform(get(PATH).headers(user("STUDENT"))).andExpect(status().isOk());
    }

    @Test
    void theRetiredLanguagesRouteIsGoneForEveryRole() throws Exception {
        for (String role : List.of("PROFESSOR", "STUDENT", "MS")) {
            mockMvc.perform(get("/api/practical-challenge/languages").headers(user(role)))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void anAnonymousCallerIsRefused() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(PATH + "/composition").contentType(MediaType.APPLICATION_JSON)
                .content("{\"technologies\":[\"java\"]}")).andExpect(status().isUnauthorized());
    }

    @Test
    void theResolverReadsSnakeCaseAndAnswersWithSnakeCaseKeysForBothRoles() throws Exception {
        when(resolver.resolve(any())).thenReturn(new TechnologySelectionResponse(1, List.of("javascript"),
                "RESOLVED", ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE, 1, ExecutionFunction.FRONTEND,
                List.of(new TechnologySelectionResponse.Component("javascript", "FRONTEND", "node")), null, null, null,
                null));

        for (String role : List.of("PROFESSOR", "STUDENT")) {
            mockMvc.perform(post(PATH + "/composition").headers(user(role)).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"technologies\":[\"javascript\"],\"execution_function\":\"FRONTEND\","
                                    + "\"challenge_type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                    + "\"composition_version\":1}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.catalog_version").value(1))
                    .andExpect(jsonPath("$.status").value("RESOLVED"))
                    .andExpect(jsonPath("$.language").value("JAVASCRIPT"))
                    .andExpect(jsonPath("$.frontend_kind").value("NONE"))
                    .andExpect(jsonPath("$.composition_version").value(1))
                    .andExpect(jsonPath("$.execution_function").value("FRONTEND"))
                    .andExpect(jsonPath("$.components[0].role").value("FRONTEND"))
                    .andExpect(jsonPath("$.questions").doesNotExist())
                    .andExpect(jsonPath("$.unsupported_reason").doesNotExist());
        }
        org.mockito.ArgumentCaptor<TechnologySelectionRequest> sent =
                org.mockito.ArgumentCaptor.forClass(TechnologySelectionRequest.class);
        org.mockito.Mockito.verify(resolver, org.mockito.Mockito.times(2)).resolve(sent.capture());
        assertThat(sent.getValue().getExecutionFunction()).isEqualTo(ExecutionFunction.FRONTEND);
        assertThat(sent.getValue().getChallengeType()).isEqualTo(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        assertThat(sent.getValue().getCompositionVersion()).isEqualTo(1);
    }

    @Test
    void theResolverReceivesTheStackIdAndAnswersAStackMismatch() throws Exception {
        when(resolver.resolve(any())).thenReturn(new TechnologySelectionResponse(1, List.of("java", "h2"),
                "UNSUPPORTED", null, null, null, null, null, null, "stack_mismatch",
                "persistence_kind H2 disagrees with the stack spring-boot, which runs with none", null));

        mockMvc.perform(post(PATH + "/composition").headers(user("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technologies\":[\"java\",\"h2\"],\"stack_id\":\"spring-boot\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNSUPPORTED"))
                .andExpect(jsonPath("$.unsupported_reason").value("stack_mismatch"));
        org.mockito.ArgumentCaptor<TechnologySelectionRequest> sent =
                org.mockito.ArgumentCaptor.forClass(TechnologySelectionRequest.class);
        org.mockito.Mockito.verify(resolver).resolve(sent.capture());
        assertThat(sent.getValue().getStackId()).isEqualTo("spring-boot");
    }

    @Test
    void aSelectionWithoutStackIdStillReachesTheResolverWithNoStack() throws Exception {
        when(resolver.resolve(any())).thenReturn(new TechnologySelectionResponse(1, List.of("java"),
                "RESOLVED", ProgrammingLanguage.JAVA, FrontendKind.NONE, 1, null,
                List.of(new TechnologySelectionResponse.Component("java", "BACKEND", "jvm")), null, null, null,
                null));

        mockMvc.perform(post(PATH + "/composition").headers(user("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technologies\":[\"java\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.stack_id").doesNotExist());
        org.mockito.ArgumentCaptor<TechnologySelectionRequest> sent =
                org.mockito.ArgumentCaptor.forClass(TechnologySelectionRequest.class);
        org.mockito.Mockito.verify(resolver).resolve(sent.capture());
        assertThat(sent.getValue().getStackId()).isNull();
    }

    @Test
    void anUnknownTechnologyAnswersAStableBadRequestCode() throws Exception {
        when(resolver.resolve(any())).thenThrow(new CompositionException(PracticalErrorCode.TECHNOLOGY_UNKNOWN,
                "Unknown technologies [cobol]"));

        mockMvc.perform(post(PATH + "/composition").headers(user("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technologies\":[\"cobol\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TECHNOLOGY_UNKNOWN"));
    }

    @Test
    void anUnknownExecutionFunctionIsRejectedBeforeTheResolverRuns() throws Exception {
        mockMvc.perform(post(PATH + "/composition").headers(user("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technologies\":[\"javascript\"],\"execution_function\":\"BOTH\"}"))
                .andExpect(status().isBadRequest());
        org.mockito.Mockito.verifyNoInteractions(resolver);
    }
}
