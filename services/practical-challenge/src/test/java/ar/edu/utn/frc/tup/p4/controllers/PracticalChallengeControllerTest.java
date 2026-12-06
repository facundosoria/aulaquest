package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeVariantRequest;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeVariantResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.exceptions.ChallengeVariantNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.MotorAuthoringContextRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.MotorAuthoringContextUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeService;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PracticalChallengeController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, MappersConfig.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class})
class PracticalChallengeControllerTest {

    private static final String BASE_PATH = "/api/practical-challenge/challenges";
    private static final String TEACHER_ONE = "20000000-0000-4000-8000-0000000000a1";
    private static final String TEACHER_TWO = "20000000-0000-4000-8000-0000000000a2";

    private static final String CHALLENGE_UUID = "123e4567-e89b-12d3-a456-426614174000";

    private static final String ACCESS_DENIED_TYPE = "https://tpi.utn.frc/errors/access-denied";

    private static final String UNAUTHENTICATED_TYPE = "https://tpi.utn.frc/errors/unauthenticated";

    private static final String VALIDATION_TYPE = "https://tpi.utn.frc/errors/validation-error";

    private static final String CHALLENGE_NOT_FOUND_TYPE = "https://tpi.utn.frc/errors/challenge-not-found";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private PracticalChallengeService service;

    /**
     * Boot 4's web slice has no security wiring: this brings it in so the
     * gateway filter and the method security run for real.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void createsAPracticalChallengeAsAProfessorUsingTheCallerIdAsCreator() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenReturn(response());

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("challenge-1"));

        verify(service).create(any(), eq("20000000-0000-4000-8000-000000000001"));
    }

    @ParameterizedTest
    @EnumSource(FrontendKind.class)
    void acceptsTheCurrentEnumFrontendKindWireMember(FrontendKind frontendKind) throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenReturn(response());

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"title\":\"Add two numbers\","
                                + "\"statement\":\"Read two numbers and print their sum.\","
                                + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                + "\"language\":\"JAVA\",\"course_id\":\"course-1\","
                                + "\"frontend_kind\":\"" + frontendKind.name() + "\"}"))
                .andExpect(status().isOk());

        org.mockito.ArgumentCaptor<PracticalChallengeRequest> captured =
                org.mockito.ArgumentCaptor.forClass(PracticalChallengeRequest.class);
        verify(service).create(captured.capture(), eq("20000000-0000-4000-8000-000000000001"));
        org.assertj.core.api.Assertions.assertThat(captured.getValue().getFrontendKind()).isEqualTo(frontendKind);
    }

    @Test
    void serializesTheFrontendKindInSnakeCase() throws Exception {
        PracticalChallengeResponse angular = response();
        angular.setFrontendKind(FrontendKind.ANGULAR);
        when(service.findById("challenge-1", "20000000-0000-4000-8000-000000000001", false)).thenReturn(angular);

        mockMvc.perform(get(BASE_PATH + "/challenge-1").headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frontend_kind").value("ANGULAR"));
    }

    @Test
    void theAnswerToAnUnknownFrontendKindNoLongerListsStatic() throws Exception {
        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"challenge-1\",\"course_id\":\"course-1\","
                                + "\"frontend_kind\":\"SVELTE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FRONTEND_KIND_UNKNOWN"))
                .andExpect(jsonPath("$.message")
                        .value("The frontend_kind must be NONE, ANGULAR, TYPESCRIPT or JAVASCRIPT"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SVELTE", "angular", " "})
    void mapsAnUnknownFrontendKindToAStableBadRequestCode(String frontendKind) throws Exception {
        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"challenge-1\",\"course_id\":\"course-1\","
                                + "\"frontend_kind\":\"" + frontendKind + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FRONTEND_KIND_UNKNOWN"));
    }

    @Test
    void mapsAFrontendKindForALanguageThatCannotRunOneToAStableBadRequestCode() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenThrow(new FrontendKindException(
                PracticalErrorCode.FRONTEND_KIND_REQUIRES_JAVA,
                "The frontend_kind 'ANGULAR' requires a backend language that runs a frontend: Java or C#"));

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"course_id\":\"course-1\","
                                + "\"frontend_kind\":\"ANGULAR\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FRONTEND_KIND_REQUIRES_JAVA"));
    }

    @Test
    void mapsEachCompositionRejectionToItsStatusAndStableCode() throws Exception {
        Object[][] cases = {
            {PracticalErrorCode.COMPOSITION_VERSION_UNSUPPORTED, 400},
            {PracticalErrorCode.COMPOSITION_VERSION_REQUIRED, 400},
            {PracticalErrorCode.EXECUTION_FUNCTION_REQUIRED, 422},
            {PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE, 422},
            {PracticalErrorCode.COMPOSITION_CONFLICT, 409}};
        for (Object[] expected : cases) {
            PracticalErrorCode code = (PracticalErrorCode) expected[0];
            when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenThrow(new CompositionException(code, "explained"));

            mockMvc.perform(post(BASE_PATH)
                            .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"course_id\":\"course-1\","
                                    + "\"language\":\"JAVASCRIPT\",\"composition_version\":1,"
                                    + "\"execution_function\":\"BACKEND\"}"))
                    .andExpect(status().is((int) expected[1]))
                    .andExpect(jsonPath("$.code").value(code.name()));
        }
    }

    @Test
    void mapsAFrontendTheStackCannotComposeToAStableUnprocessableCode() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenThrow(new FrontendKindException(
                PracticalErrorCode.FRONTEND_KIND_UNAVAILABLE,
                "Angular frontend stack is not configured for composition"));

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"course_id\":\"course-1\","
                                + "\"language\":\"JAVA\",\"frontend_kind\":\"ANGULAR\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FRONTEND_KIND_UNAVAILABLE"));
    }

    @Test
    void acceptsAHandOffWithOnlyTheChallengeIdAndCourse() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenReturn(response());

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"course_id\":\"course-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("challenge-1"));

        verify(service).create(any(), eq("20000000-0000-4000-8000-000000000001"));
    }

    @Test
    void acceptsAHandOffWithAnOptionalChallengeType() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenReturn(response());

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"course_id\":\"course-1\","
                                + "\"type\":\"REFACTORING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("challenge-1"));

        verify(service).create(any(), eq("20000000-0000-4000-8000-000000000001"));
    }

    @Test
    void rejectsAHandOffWithoutACourse() throws Exception {
        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_TYPE))
                .andExpect(jsonPath("$.message").value(containsString("courseId")));

        verify(service, never()).create(any(), any());
    }

    @Test
    void acceptsARefactoringChallengeAsAProfessor() throws Exception {
        PracticalChallengeRequest request = validRequest();
        request.setType(ChallengeType.REFACTORING);
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenReturn(response());

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
    }

    @Test
    void mapsARejectedMotorAuthoringContextToForbidden() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenThrow(
                new MotorAuthoringContextRejectedException("The challenge belongs to another professor"));

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"course_id\":\"course-1\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/authoring-context-mismatch"));
    }

    @Test
    void mapsAnUnavailableMotorAuthoringContextToServiceUnavailable() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenThrow(
                new MotorAuthoringContextUnavailableException("Motor cannot be reached"));

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + CHALLENGE_UUID + "\",\"course_id\":\"course-1\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/motor-context-unavailable"));
    }

    @Test
    void rejectsCreatingAPracticalChallengeAsAStudent() throws Exception {
        mockMvc.perform(post(BASE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ACCESS_DENIED_TYPE));

        verify(service, never()).create(any(), any());
    }

    @Test
    void rejectsCreatingAPracticalChallengeWithAServiceToken() throws Exception {
        mockMvc.perform(post(BASE_PATH)
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ACCESS_DENIED_TYPE));
    }

    @Test
    void rejectsCreatingAPracticalChallengeWithoutIdentity() throws Exception {
        mockMvc.perform(post(BASE_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(UNAUTHENTICATED_TYPE))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.title").value("Unauthenticated"))
                .andExpect(jsonPath("$.instance").value(BASE_PATH))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void rejectsAPartialCreationPayload() throws Exception {
        PracticalChallengeRequest invalid = new PracticalChallengeRequest(
                CHALLENGE_UUID,
                "Suma",
                null,
                null,
                null,
                null,
                null
        );

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_TYPE))
                .andExpect(jsonPath("$.message").value(containsString("complete challenge data")))
                .andExpect(jsonPath("$.message").value(containsString("statement")))
                .andExpect(jsonPath("$.message").value(containsString("difficulty")));
    }

    @Test
    void rejectsANonUuidChallengeIdBeforeReachingTheService() throws Exception {
        PracticalChallengeRequest invalid = validRequest();
        invalid.setChallengeId("not-a-uuid");

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("teacher-1", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_TYPE))
                .andExpect(jsonPath("$.message").value(containsString("challengeId")))
                .andExpect(jsonPath("$.message").value(containsString("UUID")));

        verify(service, never()).create(any(), any());
    }

    @Test
    void rejectsCreatingAPracticalChallengeWithoutACourse() throws Exception {
        PracticalChallengeRequest invalid = validRequest();
        invalid.setCourseId(" ");

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("complete challenge data")));

        verify(service, never()).create(any(), any());
    }

    @Test
    void listsOnlyTheChallengesOfTheCallingProfessor() throws Exception {
        when(service.findAll("20000000-0000-4000-8000-000000000001")).thenReturn(List.of(new PracticalChallengeSummaryResponse(
                "challenge-1", "Add two numbers", Difficulty.BASIC,
                Instant.parse("2026-09-17T12:00:00Z"), null, 1)));

        mockMvc.perform(get(BASE_PATH).headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Add two numbers"))
                .andExpect(jsonPath("$[0].test_count").value(nullValue()))
                .andExpect(jsonPath("$[0].variant_count").value(1));

        verify(service).findAll("20000000-0000-4000-8000-000000000001");
    }

    @Test
    void listsTheChallengesOfACourseCohortWhenItIsNamed() throws Exception {
        when(service.findAllOfCourse("cohort-1", TEACHER_TWO)).thenReturn(List.of(new PracticalChallengeSummaryResponse(
                "challenge-1", "Add two numbers", Difficulty.BASIC,
                Instant.parse("2026-09-17T12:00:00Z"), null, 2)));

        mockMvc.perform(get(BASE_PATH).param("course_cohort_id", "cohort-1")
                        .headers(user(TEACHER_TWO, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].variant_count").value(2));

        verify(service).findAllOfCourse("cohort-1", TEACHER_TWO);
        verify(service, never()).findAll(any());
    }

    @Test
    void listsPagedChallengesOfCallingProfessor() throws Exception {
        ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse paged =
                new ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse(
                        List.of(new PracticalChallengeSummaryResponse(
                                "challenge-1", "Add two numbers", Difficulty.BASIC,
                                Instant.parse("2026-09-17T12:00:00Z"), null, 1)),
                        0, 50, 1L, 1, true);
        when(service.findPaged("20000000-0000-4000-8000-000000000001", 0, 50)).thenReturn(paged);

        mockMvc.perform(get(BASE_PATH)
                        .param("page", "0")
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1))
                .andExpect(jsonPath("$.last").value(true))
                .andExpect(jsonPath("$.content[0].title").value("Add two numbers"));

        verify(service).findPaged("20000000-0000-4000-8000-000000000001", 0, 50);
        verify(service, never()).findAll(any());
    }

    @Test
    void listsPagedChallengesOfCourseCohort() throws Exception {
        ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse paged =
                new ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse(
                        List.of(new PracticalChallengeSummaryResponse(
                                "challenge-1", "Add two numbers", Difficulty.BASIC,
                                Instant.parse("2026-09-17T12:00:00Z"), null, 1)),
                        1, 20, 25L, 2, false);
        when(service.findPagedOfCourse("cohort-1", TEACHER_TWO, 1, 20)).thenReturn(paged);

        mockMvc.perform(get(BASE_PATH)
                        .param("course_cohort_id", "cohort-1")
                        .param("page", "1")
                        .param("size", "20")
                        .headers(user(TEACHER_TWO, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total_elements").value(25))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.last").value(false))
                .andExpect(jsonPath("$.content[0].title").value("Add two numbers"));

        verify(service).findPagedOfCourse("cohort-1", TEACHER_TWO, 1, 20);
        verify(service, never()).findAllOfCourse(any(), any());
    }

    @Test
    void rejectsSizeWithoutPage() throws Exception {
        mockMvc.perform(get(BASE_PATH)
                        .param("size", "20")
                        .headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isBadRequest());

        verify(service, never()).findAll(any());
        verify(service, never()).findPaged(any(), anyInt(), anyInt());
    }

    @Test
    void rejectsNegativePage() throws Exception {
        mockMvc.perform(get(BASE_PATH)
                        .param("page", "-1")
                        .headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isBadRequest());

        verify(service, never()).findPaged(any(), anyInt(), anyInt());
    }

    @Test
    void rejectsSizeLessThanOneOrGreaterThanHundred() throws Exception {
        mockMvc.perform(get(BASE_PATH)
                        .param("page", "0")
                        .param("size", "0")
                        .headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get(BASE_PATH)
                        .param("page", "0")
                        .param("size", "101")
                        .headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isBadRequest());

        verify(service, never()).findPaged(any(), anyInt(), anyInt());
    }

    @Test
    void answersForbiddenWhenTheCallerDoesNotTeachTheNamedCohort() throws Exception {
        when(service.findAllOfCourse("cohort-1", "teacher-3"))
                .thenThrow(new ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException());

        mockMvc.perform(get(BASE_PATH).param("course_cohort_id", "cohort-1")
                        .headers(user("teacher-3", "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ACCESS_DENIED_TYPE));
    }

    @Test
    void rejectsListingAsAStudentOrAServiceToken() throws Exception {
        mockMvc.perform(get(BASE_PATH).headers(user("10000000-0000-4000-8000-000000000001", "STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ACCESS_DENIED_TYPE));
        mockMvc.perform(get(BASE_PATH).headers(service("MS")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE_PATH))
                .andExpect(status().isUnauthorized());

        verify(service, never()).findAll(any());
    }

    @Test
    void passesTheCallerIdAndTheStudentFlagToTheDetailQuery() throws Exception {
        when(service.findById(eq("challenge-1"), any(), anyBoolean())).thenReturn(response());

        mockMvc.perform(get(BASE_PATH + "/challenge-1").headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository_url").value("https://github.com/org/challenge-placeholder"));
        mockMvc.perform(get(BASE_PATH + "/challenge-1").headers(user("10000000-0000-4000-8000-000000000001", "STUDENT")))
                .andExpect(status().isOk());
        mockMvc.perform(get(BASE_PATH + "/challenge-1").headers(user("40000000-0000-4000-8000-000000000001", "PROFESSOR,STUDENT")))
                .andExpect(status().isOk());

        verify(service).findById("challenge-1", "20000000-0000-4000-8000-000000000001", false);
        verify(service).findById("challenge-1", "10000000-0000-4000-8000-000000000001", true);
        verify(service).findById("challenge-1", "40000000-0000-4000-8000-000000000001", true);
    }

    @Test
    void rejectsTheDetailForAServiceTokenAndForAnonymousCallers() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/challenge-1").headers(service("MS")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE_PATH + "/challenge-1"))
                .andExpect(status().isUnauthorized());

        verify(service, never()).findById(any(), any(), anyBoolean());
    }

    @Test
    void answersNotFoundWhenTheChallengeIsHiddenFromTheCaller() throws Exception {
        when(service.findById("challenge-1", "20000000-0000-4000-8000-000000000002", false))
                .thenThrow(new PracticalChallengeNotFoundException("challenge-1"));

        mockMvc.perform(get(BASE_PATH + "/challenge-1").headers(user("20000000-0000-4000-8000-000000000002", "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(CHALLENGE_NOT_FOUND_TYPE));
    }

    @Test
    void editsTheStatementAsAProfessorUsingTheCallerId() throws Exception {
        when(service.update(eq("challenge-1"), any(), eq("20000000-0000-4000-8000-000000000001"))).thenReturn(response());

        mockMvc.perform(patch(BASE_PATH + "/challenge-1")
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest("Edited statement"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("challenge-1"));

        verify(service).update(eq("challenge-1"), any(), eq("20000000-0000-4000-8000-000000000001"));
    }

    @Test
    void rejectsEditingTheStatementAsAStudentAServiceTokenOrAnonymous() throws Exception {
        String body = objectMapper.writeValueAsString(updateRequest("Edited statement"));

        mockMvc.perform(patch(BASE_PATH + "/challenge-1")
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch(BASE_PATH + "/challenge-1")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch(BASE_PATH + "/challenge-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        verify(service, never()).update(any(), any(), any());
    }

    @Test
    void rejectsAnEditWithoutAStatement() throws Exception {
        mockMvc.perform(patch(BASE_PATH + "/challenge-1")
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest(" "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("statement")));

        verify(service, never()).update(any(), any(), any());
    }

    @Test
    void answersNotFoundWhenTheEditedChallengeIsHiddenFromTheCaller() throws Exception {
        when(service.update(eq("challenge-1"), any(), eq("20000000-0000-4000-8000-000000000002")))
                .thenThrow(new PracticalChallengeNotFoundException("challenge-1"));

        mockMvc.perform(patch(BASE_PATH + "/challenge-1")
                        .headers(user("20000000-0000-4000-8000-000000000002", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest("Edited statement"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void mapsAnUnavailableWorkspaceToServiceUnavailableOnEdit() throws Exception {
        when(service.update(eq("challenge-1"), any(), eq("20000000-0000-4000-8000-000000000001")))
                .thenThrow(new WorkspaceNotConfiguredException("not configured"));

        mockMvc.perform(patch(BASE_PATH + "/challenge-1")
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest("Edited statement"))))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void mapsAProviderRejectionWhileCreatingTheTemplateToBadGatewayNotToA500() throws Exception {
        when(service.create(any(), eq("20000000-0000-4000-8000-000000000001"))).thenThrow(new ProviderUnprocessableException(
                "The Git provider rejected the request to /repos/{owner}/{repo}/git/refs with status 422"));

        mockMvc.perform(post(BASE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-rejected"))
                .andExpect(jsonPath("$.message").value("The Git provider rejected the request"));
    }

    @Test
    void createsAVariantAsTheProfessorAnsweringCreated() throws Exception {
        when(service.createVariant("challenge-1", TEACHER_ONE, null)).thenReturn(response());

        mockMvc.perform(post(BASE_PATH + "/challenge-1/variants").headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("challenge-1"));

        verify(service).createVariant("challenge-1", TEACHER_ONE, null);
    }

    @Test
    void createsAVariantWithTheNameInTheBody() throws Exception {
        when(service.createVariant("challenge-1", TEACHER_ONE, "With recursion")).thenReturn(response());

        mockMvc.perform(post(BASE_PATH + "/challenge-1/variants").headers(user(TEACHER_ONE, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"With recursion\"}"))
                .andExpect(status().isCreated());

        verify(service).createVariant("challenge-1", TEACHER_ONE, "With recursion");
    }

    @Test
    void aVariantNameLongerThanTheLimitIsRejected() throws Exception {
        String tooLong = "x".repeat(ChallengeVariantRequest.NAME_MAX_LENGTH + 1);

        mockMvc.perform(post(BASE_PATH + "/challenge-1/variants").headers(user(TEACHER_ONE, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest());

        verify(service, never()).createVariant(any(), any(), any());
    }

    @Test
    void aStudentCannotCreateAVariant() throws Exception {
        mockMvc.perform(post(BASE_PATH + "/challenge-1/variants").headers(user("student-1", "STUDENT")))
                .andExpect(status().isForbidden());

        verify(service, never()).createVariant(any(), any(), any());
    }

    @Test
    void aVariantOfAVariantOrASokobanChallengeAnswersUnprocessableEntity() throws Exception {
        when(service.createVariant("challenge-1", TEACHER_ONE, null)).thenThrow(
                new ChallengeVariantNotAllowedException("Sokoban challenges do not support variants"));

        mockMvc.perform(post(BASE_PATH + "/challenge-1/variants").headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-variant-not-allowed"));
    }

    @Test
    void aVariantOfAnotherTeachersChallengeAnswersNotFound() throws Exception {
        when(service.createVariant("challenge-1", TEACHER_TWO, null)).thenThrow(
                new PracticalChallengeNotFoundException("challenge-1"));

        mockMvc.perform(post(BASE_PATH + "/challenge-1/variants").headers(user(TEACHER_TWO, "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(CHALLENGE_NOT_FOUND_TYPE));
    }

    @Test
    void listsThePoolWithSnakeCaseFieldsForTheCreator() throws Exception {
        when(service.findVariants("challenge-1", TEACHER_ONE)).thenReturn(List.of(
                ChallengeVariantResponse.builder()
                        .id("challenge-1")
                        .challengeId("challenge-1")
                        .provisioningStatus(ProvisioningStatus.READY)
                        .creationDatetime(Instant.parse("2026-10-01T12:00:00Z"))
                        .build(),
                ChallengeVariantResponse.builder()
                        .id("variant-2")
                        .challengeId("challenge-1")
                        .provisioningStatus(ProvisioningStatus.PROVISIONING)
                        .creationDatetime(Instant.parse("2026-10-02T12:00:00Z"))
                        .build()));

        mockMvc.perform(get(BASE_PATH + "/challenge-1/variants").headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("challenge-1"))
                .andExpect(jsonPath("$[1].challenge_id").value("challenge-1"))
                .andExpect(jsonPath("$[1].provisioning_status").value("PROVISIONING"))
                .andExpect(jsonPath("$[1].creation_datetime").value("2026-10-02T12:00:00Z"));
    }

    @Test
    void aFailedVariantCanBeRemovedFromThePool() throws Exception {
        mockMvc.perform(delete(BASE_PATH + "/challenge-1/variants/variant-1")
                        .headers(user(TEACHER_ONE, "PROFESSOR")))
                .andExpect(status().isNoContent());

        verify(service).removeVariant("challenge-1", "variant-1", TEACHER_ONE);
    }

    @Test
    void aStudentCannotListTheVariants() throws Exception {
        mockMvc.perform(get(BASE_PATH + "/challenge-1/variants").headers(user("student-1", "STUDENT")))
                .andExpect(status().isForbidden());

        verify(service, never()).findVariants(any(), any());
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "engine-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private PracticalChallengeUpdateRequest updateRequest(String statement) {
        return new PracticalChallengeUpdateRequest(statement);
    }

    private PracticalChallengeRequest validRequest() {
        return new PracticalChallengeRequest(
                CHALLENGE_UUID,
                "Add two numbers",
                "Read two numbers and print their sum.",
                Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA,
                "course-1"
        );
    }

    private PracticalChallengeResponse response() {
        return new PracticalChallengeResponse(
                "challenge-1",
                "Add two numbers",
                "Read two numbers and print their sum.",
                Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA,
                FrontendKind.NONE,
                "https://github.com/org/challenge-placeholder",
                "pending",
                null,
                null,
                null
        );
    }
}
