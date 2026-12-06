package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionAboveStudentMaxException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionBelowMinimumException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.FixedContributionAlreadyMadeException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalAlreadyFundedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.services.GoalContributionService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.math.BigDecimal;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller tests for {@link CourseGoalStudentController}: the student
 * contribution endpoint answers 202 with the effective amount, rejects invalid
 * requests before the service and keeps the status and code of every business
 * error of US-9473 (Taiga #9533). The STUDENT role gate runs through the real
 * security chain in {@code RoleEndpointMatrixAcceptanceTest} (row 23), because
 * standalone MockMvc does not evaluate {@code @PreAuthorize}.
 */
@ExtendWith(MockitoExtension.class)
class CourseGoalStudentControllerTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Long GOAL_ID = 1L;
    private static final String STUDENT_ID = "usr-student-001";
    private static final String URL = "/api/market/courses/{courseId}/goals/{goalId}/contributions";
    private static final String ERROR_TYPE = "https://tpi.utn.frc/errors/";
    private static final String KEY = "9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d";
    private static final String VALID_BODY = "{\"amount\": 500, \"idempotency_key\": \"" + KEY + "\"}";

    private MockMvc mockMvc;

    @Mock
    private GoalContributionService goalContributionService;

    @InjectMocks
    private CourseGoalStudentController controller;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setValidator(new LocalValidatorFactoryBean())
                .build();
    }

    private ResultActions postContribution(String body) throws Exception {
        return mockMvc.perform(post(URL, COURSE_ID, GOAL_ID)
                .header(IdentityHeaders.USER_ID, STUDENT_ID)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static GoalContributionRequestDto validRequest() {
        return new GoalContributionRequestDto(new BigDecimal("500"), KEY);
    }

    private static GoalContributionResponseDto accepted() {
        return GoalContributionResponseDto.builder()
                .contributionId(42L)
                .requestedAmount(new BigDecimal("500.00"))
                .effectiveAmount(new BigDecimal("200.00"))
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .myTotalAmount(new BigDecimal("200.00"))
                .goalConfirmedAmount(new BigDecimal("800.00"))
                .goalTargetAmount(new BigDecimal("1000.00"))
                .build();
    }

    private void serviceThrows(MarketException ex) {
        when(goalContributionService.contribute(any(), anyString(), anyLong(), anyString(),
                any(GoalContributionRequestDto.class))).thenThrow(ex);
    }

    @Test
    @DisplayName("POST /contributions - 202 con el monto real y el X-User-Id pasado tal cual al servicio")
    void contributeShouldAnswer202WithTheEffectiveAmount() throws Exception {
        when(goalContributionService.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID, validRequest())).thenReturn(accepted());

        postContribution(VALID_BODY)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.contribution_id").value(42))
                .andExpect(jsonPath("$.requested_amount").value(500.00))
                .andExpect(jsonPath("$.effective_amount").value(200.00))
                .andExpect(jsonPath("$.status").value("HOLD_REQUESTED"))
                .andExpect(jsonPath("$.my_total_amount").value(200.00))
                .andExpect(jsonPath("$.goal_confirmed_amount").value(800.00))
                .andExpect(jsonPath("$.goal_target_amount").value(1000.00));

        verify(goalContributionService).contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID, validRequest());
    }

    @Test
    @DisplayName("POST /contributions - repetir la clave con el mismo cuerpo responde el mismo 202 (CA4)")
    void repeatedKeyShouldAnswerTheSame202() throws Exception {
        when(goalContributionService.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID, validRequest())).thenReturn(accepted());

        postContribution(VALID_BODY).andExpect(status().isAccepted()).andExpect(jsonPath("$.contribution_id").value(42));
        postContribution(VALID_BODY).andExpect(status().isAccepted()).andExpect(jsonPath("$.contribution_id").value(42));

        verify(goalContributionService, times(2)).contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID, validRequest());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBodies")
    @DisplayName("POST /contributions - 400 validation-error sin llamar al servicio")
    void invalidBodyShouldAnswer400WithoutCallingTheService(String name, String body, String field) throws Exception {
        postContribution(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + "validation-error"))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.VALIDATION_ERROR.name()))
                .andExpect(jsonPath("$.errors[*].field", hasItem(field)));

        verifyNoInteractions(goalContributionService);
    }

    static Stream<Arguments> invalidBodies() {
        String key = "\"idempotency_key\": \"" + KEY + "\"";
        return Stream.of(
                Arguments.of("amount ausente", "{" + key + "}", "amount"),
                Arguments.of("amount cero", "{\"amount\": 0, " + key + "}", "amount"),
                Arguments.of("amount negativo", "{\"amount\": -5, " + key + "}", "amount"),
                Arguments.of("amount con decimales", "{\"amount\": 150.5, " + key + "}", "amount"),
                Arguments.of("amount de 11 dígitos", "{\"amount\": 12345678901, " + key + "}", "amount"),
                Arguments.of("clave ausente", "{\"amount\": 100}", "idempotencyKey"),
                Arguments.of("clave en blanco", "{\"amount\": 100, \"idempotency_key\": \"  \"}", "idempotencyKey"),
                Arguments.of("clave de 101 caracteres",
                        "{\"amount\": 100, \"idempotency_key\": \"" + "k".repeat(101) + "\"}", "idempotencyKey"));
    }

    @Test
    @DisplayName("POST /contributions - 400 missing-header sin X-User-Id")
    void missingUserIdShouldAnswer400() throws Exception {
        mockMvc.perform(post(URL, COURSE_ID, GOAL_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + "missing-header"));

        verifyNoInteractions(goalContributionService);
    }

    @Test
    @DisplayName("POST /contributions - 400 cuando el goalId no es numérico")
    void nonNumericGoalIdShouldAnswer400() throws Exception {
        mockMvc.perform(post(URL, COURSE_ID, "abc")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(goalContributionService);
    }

    @Test
    @DisplayName("POST /contributions - 400 contribution-below-minimum con el mínimo en params (D14)")
    void belowMinimumShouldAnswer400WithTheMinimum() throws Exception {
        serviceThrows(new ContributionBelowMinimumException(GOAL_ID, new BigDecimal("50.00")));

        postContribution(VALID_BODY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + "contribution-below-minimum"))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.MARKET_CONTRIBUTION_BELOW_MINIMUM.name()))
                .andExpect(jsonPath("$.params.min").value(50));
    }

    @Test
    @DisplayName("POST /contributions - 403 student-not-enrolled cuando el alumno no está inscripto")
    void notEnrolledStudentShouldAnswer403() throws Exception {
        serviceThrows(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID));

        postContribution(VALID_BODY)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + "student-not-enrolled"))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.MARKET_STUDENT_NOT_ENROLLED.name()));
    }

    @Test
    @DisplayName("POST /contributions - 403 course-market-disabled cuando el mercado no está habilitado")
    void disabledMarketShouldAnswer403() throws Exception {
        serviceThrows(new CourseMarketDisabledException(COURSE_ID));

        postContribution(VALID_BODY)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + "course-market-disabled"))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.MARKET_COURSE_DISABLED.name()));
    }

    @Test
    @DisplayName("POST /contributions - 404 goal-not-found cuando la meta no existe en el curso")
    void missingGoalShouldAnswer404() throws Exception {
        serviceThrows(new GoalNotFoundException("La meta colectiva con id '1' no existe en el curso 'COURSE_PROG4_2026'."));

        postContribution(VALID_BODY)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + "goal-not-found"))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.MARKET_GOAL_NOT_FOUND.name()));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("conflicts")
    @DisplayName("POST /contributions - cada 409 de la historia mantiene su type y su code")
    void businessConflictShouldAnswer409WithItsCode(MarketException ex, String slug, MarketErrorCode code)
            throws Exception {
        serviceThrows(ex);

        postContribution(VALID_BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + slug))
                .andExpect(jsonPath("$.code").value(code.name()));
    }

    static Stream<Arguments> conflicts() {
        return Stream.of(
                Arguments.of(new GoalNotOpenException("La meta '1' no está abierta a aportes."),
                        "goal-not-open", MarketErrorCode.MARKET_GOAL_NOT_OPEN),
                Arguments.of(new GoalAlreadyFundedException(GOAL_ID),
                        "goal-already-funded", MarketErrorCode.MARKET_GOAL_ALREADY_FUNDED),
                Arguments.of(new ContributionInProgressException(GOAL_ID),
                        "contribution-in-progress", MarketErrorCode.MARKET_CONTRIBUTION_IN_PROGRESS),
                Arguments.of(new ContributionAboveStudentMaxException(GOAL_ID, new BigDecimal("300.00")),
                        "contribution-above-student-max", MarketErrorCode.MARKET_CONTRIBUTION_ABOVE_STUDENT_MAX),
                Arguments.of(new FixedContributionAlreadyMadeException(GOAL_ID),
                        "fixed-contribution-already-made", MarketErrorCode.MARKET_FIXED_CONTRIBUTION_ALREADY_MADE),
                Arguments.of(new IdempotencyKeyConflictException(KEY, "un aporte distinto"),
                        "idempotency-key-conflict", MarketErrorCode.MARKET_IDEMPOTENCY_KEY_CONFLICT));
    }

    @Test
    @DisplayName("POST /contributions - 503 cuando Cursos no responde")
    void unavailableCourseServiceShouldAnswer503() throws Exception {
        serviceThrows(new CourseServiceUnavailableException());

        postContribution(VALID_BODY)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR_TYPE + "course-service-unavailable"))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.SERVICE_UNAVAILABLE.name()));
    }
}
