package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalDurationExceededException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalEditNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.exceptions.RewardItemTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.GoalManageService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller tests for {@link CourseGoalManageController} verifying happy
 * paths, error mappings, professor authorization, and validation (US-9465).
 */
@ExtendWith(MockitoExtension.class)
class CourseGoalManageControllerTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String BASE_URL = "/api/market/courses/{courseId}/goals";
    private static final String GOAL_URL = BASE_URL + "/{goalId}";
    private static final String PUBLISH_URL = BASE_URL + "/{goalId}/publish";
    private static final String CANCEL_URL = BASE_URL + "/{goalId}/cancel";
    private static final String USER_ID = "201";
    private static final Long GOAL_ID = 10L;

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    private MockMvc mockMvc;

    @Mock
    private GoalManageService goalManageService;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @Mock
    private CourseMembershipService courseMembershipService;

    @InjectMocks
    private CourseGoalManageController goalManageController;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(goalManageController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setValidator(new LocalValidatorFactoryBean())
                .build();
    }

    private static Authentication principal(String userId, String... roles) {
        List<SimpleGrantedAuthority> authorities = Arrays.stream(roles)
                .map(SimpleGrantedAuthority::new)
                .toList();
        return new UsernamePasswordAuthenticationToken(userId, "N/A", authorities);
    }

    private GoalCreateRequestDto buildValidCreateRequest() {
        return GoalCreateRequestDto.builder()
                .title("Comprar servidor de base de datos")
                .description("Meta comunitaria para el laboratorio")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(new GoalExternalBenefitDto("Servidor Cloud", "Acceso para todos", null))
                .targetAmount(new BigDecimal("1500.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("50.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .closesAt(LocalDateTime.now().plusDays(20))
                .onFailure(GoalFailurePolicy.REFUND)
                .publish(Boolean.FALSE)
                .build();
    }

    private GoalResponseDto buildGoalResponseDto(GoalStatus status) {
        return GoalResponseDto.builder()
                .goalId(GOAL_ID)
                .title("Comprar servidor de base de datos")
                .description("Meta comunitaria para el laboratorio")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(new GoalExternalBenefitDto("Servidor Cloud", "Acceso para todos", null))
                .targetAmount(new BigDecimal("1500.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .hasContributions(false)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("50.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(20))
                .status(status)
                .build();
    }

    // =========================================================================
    // POST /api/market/courses/{courseId}/goals (createGoal)
    // =========================================================================

    @Test
    @DisplayName("POST /goals - 201 CREATED con GoalResponseDto en caso feliz")
    void createGoal_happyPath_returns201() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();
        GoalResponseDto response = buildGoalResponseDto(GoalStatus.DRAFT);

        when(goalManageService.create(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(USER_ID), any(GoalCreateRequestDto.class)))
                .thenReturn(response);

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.goal_id").value(GOAL_ID))
                .andExpect(jsonPath("$.title").value("Comprar servidor de base de datos"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.has_contributions").value(false))
                .andExpect(jsonPath("$.target_amount").value(1500.00))
                .andExpect(jsonPath("$.committed_amount").value(0))
                .andExpect(jsonPath("$.confirmed_amount").value(0))
                .andExpect(jsonPath("$.contributors_count").value(0))
                .andExpect(jsonPath("$.min_contribution").value(50.00))
                .andExpect(jsonPath("$.max_per_student").value(300.00))
                .andExpect(jsonPath("$.on_failure").value("REFUND"))
                .andExpect(jsonPath("$.goalId").doesNotExist())
                .andExpect(jsonPath("$.hasContributions").doesNotExist())
                .andExpect(jsonPath("$.targetAmount").doesNotExist())
                .andExpect(jsonPath("$.committedAmount").doesNotExist())
                .andExpect(jsonPath("$.confirmedAmount").doesNotExist())
                .andExpect(jsonPath("$.contributorsCount").doesNotExist())
                .andExpect(jsonPath("$.minContribution").doesNotExist())
                .andExpect(jsonPath("$.maxPerStudent").doesNotExist())
                .andExpect(jsonPath("$.onFailure").doesNotExist());

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());
    }

    @Test
    @DisplayName("POST /goals - 400 Bad Request cuando falta header X-User-Id")
    void createGoal_missingUserId_returns400MissingHeader() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"));
    }

    @Test
    @DisplayName("POST /goals - 403 Forbidden cuando X-User-Id está en blanco")
    void createGoal_blankUserId_returns403ProfessorNotAssigned() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, "   ")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("   ", "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("POST /goals - 400 Bad Request cuando falla bean validation")
    void createGoal_validationFailure_returns400ValidationError() throws Exception {
        GoalCreateRequestDto invalidRequest = GoalCreateRequestDto.builder()
                .title("")
                .targetAmount(new BigDecimal("-10.00"))
                .build();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"));
    }

    @Test
    @DisplayName("POST /goals - 400 Bad Request cuando target_amount es fraccionario (500.75)")
    void createGoal_fractionalTargetAmount_returns400ValidationError() throws Exception {
        GoalCreateRequestDto invalidRequest = buildValidCreateRequest();
        // Override targetAmount to 500.75
        invalidRequest = GoalCreateRequestDto.builder()
                .title(invalidRequest.title())
                .description(invalidRequest.description())
                .benefitType(invalidRequest.benefitType())
                .externalBenefit(invalidRequest.externalBenefit())
                .rewardItem(invalidRequest.rewardItem())
                .targetAmount(new BigDecimal("500.75"))
                .contributionMode(invalidRequest.contributionMode())
                .closesAt(invalidRequest.closesAt())
                .publish(true)
                .build();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[?(@.field == 'targetAmount')].message")
                        .value("El monto objetivo debe ser un número entero de monedas"));

        verify(goalManageService, never()).create(any(), any(), any(), any());
    }

    @Test
    @DisplayName("POST /goals - 400 Bad Request cuando tipo de ítem no es permitido")
    void createGoal_rewardItemTypeNotAllowed_returns400() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        when(goalManageService.create(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(USER_ID), any(GoalCreateRequestDto.class)))
                .thenThrow(new RewardItemTypeNotAllowedException("reward_item.item_type",
                        "Solo se permiten boosts SHIELD y PER_EXAM."));

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/reward-item-type-not-allowed"))
                .andExpect(jsonPath("$.errors[0].field").value("reward_item.item_type"));
    }

    @Test
    @DisplayName("POST /goals - 400 Bad Request cuando duración excede 2 meses")
    void createGoal_goalDurationExceeded_returns400() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        when(goalManageService.create(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(USER_ID), any(GoalCreateRequestDto.class)))
                .thenThrow(new GoalDurationExceededException("closes_at",
                        "La duración de la meta no puede superar 2 meses."));

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-duration-exceeded"))
                .andExpect(jsonPath("$.errors[0].field").value("closes_at"));
    }

    @Test
    @DisplayName("POST /goals - 400 Bad Request cuando parámetros violan reglas de negocio (§3.1)")
    void createGoal_goalInvalidParameters_returns400() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        when(goalManageService.create(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(USER_ID), any(GoalCreateRequestDto.class)))
                .thenThrow(new GoalInvalidParametersException("benefit_type",
                        "Debe especificar recompensa de ítem o beneficio externo, nunca ambos."));

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-invalid-parameters"))
                .andExpect(jsonPath("$.errors[0].field").value("benefit_type"));
    }

    @Test
    @DisplayName("POST /goals - 403 Forbidden cuando el mercado del curso está deshabilitado")
    void createGoal_courseMarketDisabled_returns403() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-market-disabled"));
    }

    @Test
    @DisplayName("POST /goals - 403 Forbidden cuando el docente no está asignado al curso")
    void createGoal_professorNotAssigned_returns403() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        doThrow(new ProfessorNotAssignedToCourseException("Docente no asignado"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("POST /goals - 403 Forbidden cuando el docente tiene acceso solo lectura")
    void createGoal_professorReadOnly_returns403() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        doThrow(new ProfessorReadOnlyException("Docente de solo lectura"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-read-only"));
    }

    @Test
    @DisplayName("POST /goals - 403 Forbidden cuando el usuario carece de rol docente")
    void createGoal_nonInstructorRole_returns403() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("POST /goals - 503 Service Unavailable cuando Cursos falla")
    void createGoal_courseServiceUnavailable_returns503() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();

        doThrow(new CourseServiceUnavailableException("Servicio de cursos caído"))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-service-unavailable"));
    }

    @Test
    @DisplayName("POST /goals - 201 CREATED cuando rol ADMIN bypasses la verificación de asignación")
    void createGoal_adminRole_bypassesProfessorCheck() throws Exception {
        GoalCreateRequestDto request = buildValidCreateRequest();
        GoalResponseDto response = buildGoalResponseDto(GoalStatus.DRAFT);

        when(goalManageService.create(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(USER_ID), any(GoalCreateRequestDto.class)))
                .thenReturn(response);

        mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.goal_id").value(GOAL_ID));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);
        verify(courseMembershipService, never()).requireCourseStaff(any(), any(), any(), any());
    }

    // =========================================================================
    // PATCH /api/market/courses/{courseId}/goals/{goalId} (updateGoal)
    // =========================================================================

    @Test
    @DisplayName("PATCH /goals/{id} - 200 OK con GoalResponseDto actualizado")
    void updateGoal_happyPath_returns200() throws Exception {
        GoalUpdateRequestDto request = GoalUpdateRequestDto.builder()
                .title("Título actualizado")
                .targetAmount(new BigDecimal("1200.00"))
                .build();
        GoalResponseDto response = buildGoalResponseDto(GoalStatus.DRAFT);

        when(goalManageService.update(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(GOAL_ID), any(GoalUpdateRequestDto.class)))
                .thenReturn(response);

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goal_id").value(GOAL_ID));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());
    }

    @Test
    @DisplayName("PATCH /goals/{id} - 202 Accepted con pending_closes_at cuando la extensión de plazo queda pendiente (D20)")
    void updateGoal_pendingExtension_returns202Accepted() throws Exception {
        LocalDateTime newClosesAt = LocalDateTime.now().plusDays(25);
        GoalUpdateRequestDto request = GoalUpdateRequestDto.builder()
                .closesAt(newClosesAt)
                .build();
        GoalResponseDto response = GoalResponseDto.builder()
                .goalId(GOAL_ID)
                .title("Comprar servidor de base de datos")
                .description("Meta comunitaria para el laboratorio")
                .benefitType(GoalBenefitType.EXTERNAL)
                .targetAmount(new BigDecimal("1500.00"))
                .committedAmount(new BigDecimal("300.00"))
                .confirmedAmount(new BigDecimal("300.00"))
                .contributorsCount(2)
                .hasContributions(true)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(20))
                .pendingClosesAt(newClosesAt)
                .status(GoalStatus.OPEN)
                .build();

        when(goalManageService.update(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(GOAL_ID), any(GoalUpdateRequestDto.class)))
                .thenReturn(response);

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.goal_id").value(GOAL_ID))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.pending_closes_at").isNotEmpty())
                .andExpect(jsonPath("$.has_contributions").value(true));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());
    }

    @Test
    @DisplayName("PATCH /goals/{id} - 400 Bad Request cuando falla bean validation")
    void updateGoal_validationFailure_returns400ValidationError() throws Exception {
        GoalUpdateRequestDto invalidRequest = GoalUpdateRequestDto.builder()
                .targetAmount(new BigDecimal("-10.00"))
                .build();

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"));
    }

    @Test
    @DisplayName("PATCH /goals/{id} - 403 Forbidden cuando el usuario carece de rol docente")
    void updateGoal_nonInstructorRole_returns403() throws Exception {
        GoalUpdateRequestDto request = GoalUpdateRequestDto.builder()
                .title("Nuevo título")
                .build();

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("PATCH /goals/{id} - 403 Forbidden cuando el docente no está asignado al curso")
    void updateGoal_professorNotAssigned_returns403() throws Exception {
        GoalUpdateRequestDto request = GoalUpdateRequestDto.builder()
                .title("Nuevo título")
                .build();

        doThrow(new ProfessorNotAssignedToCourseException("Docente no asignado"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("PATCH /goals/{id} - 404 Not Found cuando la meta no existe")
    void updateGoal_goalNotFound_returns404() throws Exception {
        GoalUpdateRequestDto request = GoalUpdateRequestDto.builder()
                .title("Título")
                .build();

        when(goalManageService.update(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(GOAL_ID), any(GoalUpdateRequestDto.class)))
                .thenThrow(new GoalNotFoundException("Meta no encontrada"));

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-found"));
    }

    @Test
    @DisplayName("PATCH /goals/{id} - 409 Conflict cuando edición no es permitida (D12)")
    void updateGoal_editNotAllowed_returns409() throws Exception {
        GoalUpdateRequestDto request = GoalUpdateRequestDto.builder()
                .targetAmount(new BigDecimal("2000.00"))
                .build();

        when(goalManageService.update(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(GOAL_ID), any(GoalUpdateRequestDto.class)))
                .thenThrow(new GoalEditNotAllowedException("target_amount",
                        "El monto objetivo no puede incrementarse habiendo aportes."));

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-edit-not-allowed"))
                .andExpect(jsonPath("$.errors[0].field").value("target_amount"));
    }

    // =========================================================================
    // POST /api/market/courses/{courseId}/goals/{goalId}/publish (publishGoal)
    // =========================================================================

    @Test
    @DisplayName("POST /goals/{id}/publish - 200 OK con GoalResponseDto en OPEN")
    void publishGoal_happyPath_returns200() throws Exception {
        GoalResponseDto response = buildGoalResponseDto(GoalStatus.OPEN);

        when(goalManageService.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID)).thenReturn(response);

        mockMvc.perform(post(PUBLISH_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goal_id").value(GOAL_ID))
                .andExpect(jsonPath("$.status").value("OPEN"));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());
    }

    @Test
    @DisplayName("POST /goals/{id}/publish - 404 Not Found cuando la meta no existe")
    void publishGoal_goalNotFound_returns404() throws Exception {
        when(goalManageService.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenThrow(new GoalNotFoundException("Meta no encontrada"));

        mockMvc.perform(post(PUBLISH_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-found"));
    }

    @Test
    @DisplayName("POST /goals/{id}/publish - 403 Forbidden cuando el usuario carece de rol docente")
    void publishGoal_nonInstructorRole_returns403() throws Exception {
        mockMvc.perform(post(PUBLISH_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("POST /goals/{id}/publish - 403 Forbidden cuando el docente no está asignado al curso")
    void publishGoal_professorNotAssigned_returns403() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Docente no asignado"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());

        mockMvc.perform(post(PUBLISH_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("POST /goals/{id}/publish - 409 Conflict cuando meta no está en DRAFT")
    void publishGoal_notDraft_returns409() throws Exception {
        when(goalManageService.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenThrow(new GoalEditNotAllowedException("Solo se pueden publicar metas en estado DRAFT."));

        mockMvc.perform(post(PUBLISH_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-edit-not-allowed"));
    }

    @Test
    @DisplayName("POST /goals/{id}/publish - 409 Conflict cuando se lanza GoalNotOpenException")
    void publishGoal_goalNotOpen_returns409() throws Exception {
        when(goalManageService.publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenThrow(new GoalNotOpenException("La meta no está abierta para la operación."));

        mockMvc.perform(post(PUBLISH_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-open"));
    }

    // =========================================================================
    // DELETE /api/market/courses/{courseId}/goals/{goalId} (discardGoal)
    // =========================================================================

    @Test
    @DisplayName("DELETE /goals/{id} - 204 No Content cuando se descarta borrador con éxito")
    void discardGoal_happyPath_returns204() throws Exception {
        doNothing().when(goalManageService).discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        mockMvc.perform(delete(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNoContent());

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());
        verify(goalManageService).discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);
    }

    @Test
    @DisplayName("DELETE /goals/{id} - 403 Forbidden cuando el usuario carece de rol docente")
    void discardGoal_nonInstructorRole_returns403() throws Exception {
        mockMvc.perform(delete(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("DELETE /goals/{id} - 403 Forbidden cuando el docente no está asignado al curso")
    void discardGoal_professorNotAssigned_returns403() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Docente no asignado"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());

        mockMvc.perform(delete(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("DELETE /goals/{id} - 404 Not Found cuando meta a descartar no existe")
    void discardGoal_goalNotFound_returns404() throws Exception {
        doThrow(new GoalNotFoundException("Meta no encontrada"))
                .when(goalManageService).discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        mockMvc.perform(delete(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-found"));
    }

    @Test
    @DisplayName("DELETE /goals/{id} - 409 Conflict cuando meta a descartar no está en DRAFT")
    void discardGoal_notDraft_returns409() throws Exception {
        doThrow(new GoalEditNotAllowedException("Solo se pueden descartar metas en estado DRAFT."))
                .when(goalManageService).discard(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        mockMvc.perform(delete(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-edit-not-allowed"));
    }

    // =========================================================================
    // POST /api/market/courses/{courseId}/goals/{goalId}/cancel (cancelGoal)
    // =========================================================================

    @Test
    @DisplayName("POST /goals/{id}/cancel - 200 OK cuando se cancela meta OPEN con éxito")
    void cancelGoal_happyPath_returns200() throws Exception {
        GoalResponseDto responseDto = buildGoalResponseDto(GoalStatus.CANCELLED);

        when(goalManageService.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID)).thenReturn(responseDto);

        mockMvc.perform(post(CANCEL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goal_id").value(GOAL_ID))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());
        verify(goalManageService).cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);
    }

    @Test
    @DisplayName("POST /goals/{id}/cancel - 403 Forbidden cuando el usuario carece de rol docente")
    void cancelGoal_nonInstructorRole_returns403() throws Exception {
        mockMvc.perform(post(CANCEL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("POST /goals/{id}/cancel - 403 Forbidden cuando el docente no está asignado al curso")
    void cancelGoal_professorNotAssigned_returns403() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Docente no asignado"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(USER_ID), eq(CourseAccessLevel.WRITE), any());

        mockMvc.perform(post(CANCEL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("POST /goals/{id}/cancel - 404 Not Found cuando la meta no existe")
    void cancelGoal_goalNotFound_returns404() throws Exception {
        when(goalManageService.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenThrow(new GoalNotFoundException("Meta no encontrada"));

        mockMvc.perform(post(CANCEL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-found"));
    }

    @Test
    @DisplayName("POST /goals/{id}/cancel - 409 Conflict cuando meta no está en OPEN (goal-not-open)")
    void cancelGoal_goalNotOpen_returns409() throws Exception {
        when(goalManageService.cancel(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenThrow(new GoalNotOpenException("Solo se pueden cancelar metas en estado OPEN."));

        mockMvc.perform(post(CANCEL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-open"));
    }

    @Test
    @DisplayName("POST /goals/{id}/cancel - 503 Service Unavailable cuando Cursos no está disponible")
    void cancelGoal_courseServiceUnavailable_returns503() throws Exception {
        doThrow(new CourseServiceUnavailableException("Cursos no disponible"))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, USER_ID);

        mockMvc.perform(post(CANCEL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, USER_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-service-unavailable"));
    }

    @Test
    @DisplayName("POST /goals/{id}/cancel - 400 Bad Request cuando falta X-User-Id")
    void cancelGoal_missingUserId_returns400() throws Exception {
        mockMvc.perform(post(CANCEL_URL, COURSE_ID, GOAL_ID)
                        .principal(principal(USER_ID, "ROLE_PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }
}
