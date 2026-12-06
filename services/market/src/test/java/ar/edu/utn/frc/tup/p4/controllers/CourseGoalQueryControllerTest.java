package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalMyContributionDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalNonContributorDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalProfessorViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRejectedIncreaseDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalStudentViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.models.GoalListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.GoalQueryService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller tests for {@link CourseGoalQueryController}: goal listing and
 * detail for enrolled students and course professors (US-9478).
 */
@ExtendWith(MockitoExtension.class)
class CourseGoalQueryControllerTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String BASE_URL = "/api/market/courses/{courseId}/goals";
    private static final String GOAL_URL = BASE_URL + "/{goalId}";
    private static final String CONTRIBUTORS_URL = GOAL_URL + "/contributors";
    private static final String SUMMARY_URL = CONTRIBUTORS_URL + "/summary";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String PROFESSOR_ID = "usr-prof-001";
    private static final Long GOAL_ID = 10L;
    private static final String TYPE = "$.type";

    private MockMvc mockMvc;

    @Mock
    private GoalQueryService goalQueryService;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @Mock
    private CourseMembershipService courseMembershipService;

    @InjectMocks
    private CourseGoalQueryController controller;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .build();
    }

    private static Authentication principal(String userId, String... roles) {
        List<SimpleGrantedAuthority> authorities = Arrays.stream(roles)
                .map(SimpleGrantedAuthority::new)
                .toList();
        return new UsernamePasswordAuthenticationToken(userId, "N/A", authorities);
    }

    private static GoalSummaryDto summary() {
        return GoalSummaryDto.builder()
                .goalId(GOAL_ID)
                .title("Proyector")
                .status(GoalStatus.OPEN)
                .benefitType(GoalBenefitType.EXTERNAL)
                .contributionMode(GoalContributionMode.FREE)
                .targetAmount(new BigDecimal("1000.00"))
                .confirmedAmount(new BigDecimal("250.00"))
                .progressPercent(25)
                .contributorsCount(3)
                .closesAt(LocalDateTime.of(2026, 12, 1, 23, 59))
                .remainingSeconds(3600L)
                .build();
    }

    private static GoalStudentViewDto studentView() {
        return GoalStudentViewDto.builder()
                .goalId(GOAL_ID)
                .title("Proyector")
                .status(GoalStatus.OPEN)
                .targetAmount(new BigDecimal("1000.00"))
                .confirmedAmount(new BigDecimal("250.00"))
                .progressPercent(25)
                .myContribution(GoalMyContributionDto.builder()
                        .confirmedAmount(new BigDecimal("100.00"))
                        .pendingAmount(BigDecimal.ZERO)
                        .remainingAllowance(new BigDecimal("100.00"))
                        .lastRejectedIncrease(GoalRejectedIncreaseDto.builder()
                                .amount(new BigDecimal("50.00"))
                                .reason("INSUFFICIENT_BALANCE")
                                .rejectedAt(LocalDateTime.of(2026, 3, 4, 10, 30))
                                .build())
                        .build())
                .build();
    }

    private static GoalProfessorViewDto professorView() {
        return GoalProfessorViewDto.builder()
                .goalId(GOAL_ID)
                .title("Proyector")
                .status(GoalStatus.DRAFT)
                .targetAmount(new BigDecimal("1000.00"))
                .confirmedAmount(BigDecimal.ZERO)
                .progressPercent(0)
                .committedAmount(new BigDecimal("300.00"))
                .hasContributions(true)
                .build();
    }

    // ------------------------------------------------------------- listing

    @Test
    @DisplayName("GET /goals - 200 para el alumno inscripto con content y page.total_elements")
    void listGoals_student_returnsPage() throws Exception {
        when(goalQueryService.listForStudent(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].goal_id").value(10))
                .andExpect(jsonPath("$.content[0].progress_percent").value(25))
                .andExpect(jsonPath("$.content[0].remaining_seconds").value(3600))
                .andExpect(jsonPath("$.content[0].committed_amount").doesNotExist())
                .andExpect(jsonPath("$.page.total_elements").value(1));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, STUDENT_ID);
        verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
        verify(goalQueryService, never()).listForProfessor(any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET /goals - el docente asignado lista con la vista docente y sin pasar por el servicio de alumno")
    void listGoals_professor_usesProfessorListing() throws Exception {
        when(goalQueryService.listFiltered(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(GoalListQuery.class), eq(false),
                any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(BASE_URL, COURSE_ID).param("status", "DRAFT")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.total_elements").value(1));

        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());
        ArgumentCaptor<GoalListQuery> filters = ArgumentCaptor.forClass(GoalListQuery.class);
        verify(goalQueryService).listFiltered(eq(TestOrganizations.ORG_A), eq(COURSE_ID), filters.capture(), eq(false),
                any(Pageable.class));
        assertThat(filters.getValue().statuses()).containsExactly(GoalStatus.DRAFT);
        verify(goalQueryService, never()).listForStudent(any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET /goals - pagina por createdAt descendente, 20 por defecto y 100 como tope")
    void listGoals_pagingDefaultsAndCap() throws Exception {
        when(goalQueryService.listForStudent(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isOk());
        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "2").param("size", "500")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isOk());

        verify(goalQueryService, org.mockito.Mockito.times(2))
                .listForStudent(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(null), captor.capture());
        Pageable byDefault = captor.getAllValues().get(0);
        Pageable capped = captor.getAllValues().get(1);
        assertThat(byDefault.getPageSize()).isEqualTo(20);
        assertThat(byDefault.getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
        assertThat(capped.getPageSize()).isEqualTo(100);
        assertThat(capped.getPageNumber()).isEqualTo(2);
    }

    @Test
    @DisplayName("GET /goals - 400 con un status que no existe")
    void listGoals_unknownStatus_returns400() throws Exception {
        mockMvc.perform(get(BASE_URL, COURSE_ID).param("status", "NOPE")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(goalQueryService);
    }

    @Test
    void listGoals_filteredStudentPageBindsQueryAndKeepsMembershipChecks() throws Exception {
        when(goalQueryService.listFiltered(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(GoalListQuery.class), eq(true),
                any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary()), PageRequest.of(35, 3), 106));
        mockMvc.perform(get(BASE_URL, COURSE_ID).param("page", "35").param("size", "3")
                        .param("statuses", "OPEN,SETTLING,FORFEITING").param("benefit_type", "EXTERNAL")
                        .param("contribution_mode", "FREE,FIXED").param("q", "proyector").param("sort", "NAME")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.total_elements").value(106))
                .andExpect(jsonPath("$.page.total_pages").value(36));
        ArgumentCaptor<GoalListQuery> filters = ArgumentCaptor.forClass(GoalListQuery.class);
        ArgumentCaptor<Pageable> paging = ArgumentCaptor.forClass(Pageable.class);
        verify(goalQueryService).listFiltered(eq(TestOrganizations.ORG_A), eq(COURSE_ID), filters.capture(), eq(true),
                paging.capture());
        assertThat(filters.getValue().statuses()).containsExactly(GoalStatus.OPEN, GoalStatus.SETTLING, GoalStatus.FORFEITING);
        assertThat(filters.getValue().benefitType()).isEqualTo(GoalBenefitType.EXTERNAL);
        assertThat(filters.getValue().contributionModes()).containsExactly(GoalContributionMode.FREE, GoalContributionMode.FIXED);
        assertThat(filters.getValue().search()).isEqualTo("proyector");
        assertThat(filters.getValue().order()).isEqualTo(GoalListQuery.Order.NAME);
        assertThat(paging.getValue().getPageNumber()).isEqualTo(35);
        verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, STUDENT_ID);
    }

    @Test
    void filteredProfessorPageLeavesTheOrderToTheSpecificationAndKeepsProfessorVisibility() throws Exception {
        when(goalQueryService.listFiltered(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(GoalListQuery.class), eq(false), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary()), PageRequest.of(20, 6), 121));
        mockMvc.perform(get(BASE_URL, COURSE_ID).param("q", "meta").param("benefit_type", "ITEM")
                        .param("page", "20").param("size", "6")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.total_elements").value(121));
        ArgumentCaptor<Pageable> paging = ArgumentCaptor.forClass(Pageable.class);
        verify(goalQueryService).listFiltered(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(GoalListQuery.class), eq(false), paging.capture());
        // Finished goals last, newest first: the specification orders, so the page carries no sort.
        assertThat(paging.getValue().getSort()).isEqualTo(Sort.unsorted());
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());
    }

    // ------------------------------------------------------------- detail

    @Test
    @DisplayName("GET /goals/{id} - 200 para el alumno con my_contribution y sin committed_amount ni professor_id")
    void getGoal_student_returnsStudentView() throws Exception {
        when(goalQueryService.getForStudent(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID)).thenReturn(studentView());

        mockMvc.perform(get(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.my_contribution.confirmed_amount").value(100.00))
                .andExpect(jsonPath("$.my_contribution.remaining_allowance").value(100.00))
                .andExpect(jsonPath("$.my_contribution.last_rejected_increase.amount").value(50.00))
                .andExpect(jsonPath("$.my_contribution.last_rejected_increase.reason").value("INSUFFICIENT_BALANCE"))
                .andExpect(jsonPath("$.my_contribution.last_rejected_increase.rejected_at").exists())
                .andExpect(jsonPath("$.committed_amount").doesNotExist())
                .andExpect(jsonPath("$.professor_id").doesNotExist())
                .andExpect(jsonPath("$.has_contributions").doesNotExist());

        verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("GET /goals/{id} - 200 para el docente asignado con committed_amount y sin my_contribution")
    void getGoal_professor_returnsProfessorView() throws Exception {
        when(goalQueryService.getForProfessor(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID)).thenReturn(professorView());

        mockMvc.perform(get(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.committed_amount").value(300.00))
                .andExpect(jsonPath("$.has_contributions").value(true))
                .andExpect(jsonPath("$.my_contribution").doesNotExist());

        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());
    }

    @Test
    @DisplayName("GET /goals/{id} - el ADMIN recibe la vista docente sin chequeo de asignacion")
    void getGoal_admin_skipsAssignmentCheck() throws Exception {
        when(goalQueryService.getForProfessor(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID)).thenReturn(professorView());

        mockMvc.perform(get(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, "admin-1")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("admin-1", "ROLE_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.committed_amount").value(300.00));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, "admin-1");
        verify(courseMembershipService, never()).requireCourseStaff(any(), any(), any(), any());
        verify(courseMembershipService, never()).requireStudent(any(), any());
    }

    @Test
    @DisplayName("GET /goals/{id} - 404 para una meta inexistente")
    void getGoal_missingGoal_returns404() throws Exception {
        when(goalQueryService.getForStudent(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID))
                .thenThrow(new GoalNotFoundException("no existe"));

        mockMvc.perform(get(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/goal-not-found"));
    }

    // ------------------------------------------------------------- access

    @Test
    @DisplayName("GET /goals - 403 para un alumno no inscripto")
    void listGoals_studentNotEnrolled_returns403() throws Exception {
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/student-not-enrolled"));

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals/{id} - 403 para un docente de otro curso")
    void getGoal_professorOfAnotherCourse_returns403() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Docente no asignado"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());

        mockMvc.perform(get(GOAL_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/professor-not-assigned"));

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals - 403 cuando el mercado del curso esta deshabilitado")
    void listGoals_marketDisabled_returns403() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, STUDENT_ID);

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(goalQueryService);
        verify(courseMembershipService, never()).requireStudent(any(), any());
    }

    @Test
    @DisplayName("GET /goals - 400 cuando falta el header X-User-Id, igual que en gestion")
    void listGoals_missingUserId_returns400() throws Exception {
        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/missing-header"));

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals - 403 cuando X-User-Id esta en blanco, igual que en gestion")
    void listGoals_blankUserId_returns403() throws Exception {
        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, "   ")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("   ", "ROLE_PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/professor-not-assigned"));

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals - 403 student-not-enrolled cuando el alumno manda X-User-Id en blanco")
    void listGoals_studentBlankUserId_returns403StudentNotEnrolled() throws Exception {
        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, "   ")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("   ", "ROLE_STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/student-not-enrolled"));

        verifyNoInteractions(goalQueryService);
        verifyNoInteractions(courseMarketAvailabilityService);
    }

    @Test
    @DisplayName("GET /goals - 403 cuando el rol no es alumno, docente, gestor ni admin")
    void listGoals_otherRole_returns403() throws Exception {
        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, "service-1")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("service-1", "ROLE_MS")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals - el gestor de la cohorte lista con la vista docente y su propia membresía")
    void listGoals_gestorOfTheCohort_usesProfessorListing() throws Exception {
        when(goalQueryService.listFiltered(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(GoalListQuery.class), eq(false),
                any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, "gestor-1")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("gestor-1", "ROLE_GESTOR")))
                .andExpect(status().isOk());

        verify(courseMembershipService).requireCourseStaff(
                COURSE_ID, "gestor-1", CourseAccessLevel.READ, Set.of(UserRole.GESTOR));
        verify(goalQueryService, never()).listForStudent(any(), any(), any(), any());
    }

    // ------------------------------------------------------------- contributors

    private static GoalContributorsDto contributors(GoalContributionMode mode, boolean withAmount,
                                                    boolean rosterAvailable) {
        return GoalContributorsDto.builder()
                .goalId(GOAL_ID)
                .contributionMode(mode)
                .contributors(List.of(GoalContributorDto.builder()
                        .studentId("s-1")
                        .displayName("Ana Pérez")
                        .status(GoalContributionStatus.HELD)
                        .confirmedAmount(withAmount ? new BigDecimal("100.00") : null)
                        .build()))
                .nonContributors(rosterAvailable
                        ? List.of(new GoalNonContributorDto("s-2", "Luis Gómez")) : List.of())
                .nonContributorsAvailable(rosterAvailable)
                .build();
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - 200 para el docente asignado con la forma snake_case")
    void getContributors_professor_returnsFreeShape() throws Exception {
        when(goalQueryService.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenReturn(contributors(GoalContributionMode.FREE, true, true));

        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goal_id").value(10))
                .andExpect(jsonPath("$.contribution_mode").value("FREE"))
                .andExpect(jsonPath("$.contributors[0].student_id").value("s-1"))
                .andExpect(jsonPath("$.contributors[0].display_name").value("Ana Pérez"))
                .andExpect(jsonPath("$.contributors[0].status").value("HELD"))
                .andExpect(jsonPath("$.contributors[0].confirmed_amount").value(100.00))
                .andExpect(jsonPath("$.non_contributors[0].student_id").value("s-2"))
                .andExpect(jsonPath("$.non_contributors[0].display_name").value("Luis Gómez"))
                .andExpect(jsonPath("$.non_contributors_available").value(true));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - en una meta FIXED confirmed_amount no aparece en el JSON")
    void getContributors_fixedGoal_omitsConfirmedAmount() throws Exception {
        when(goalQueryService.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenReturn(contributors(GoalContributionMode.FIXED, false, true));

        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contribution_mode").value("FIXED"))
                .andExpect(jsonPath("$.contributors[0].student_id").value("s-1"))
                .andExpect(jsonPath("$.contributors[0].confirmed_amount").doesNotExist());
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - el ADMIN recibe 200 sin chequeo de asignacion")
    void getContributors_admin_skipsAssignmentCheck() throws Exception {
        when(goalQueryService.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenReturn(contributors(GoalContributionMode.FREE, true, true));

        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, "admin-1")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("admin-1", "ROLE_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contributors[0].student_id").value("s-1"));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, "admin-1");
        verify(courseMembershipService, never()).requireCourseStaff(any(), any(), any(), any());
        verify(courseMembershipService, never()).requireStudent(any(), any());
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - 403 para un alumno (el filtro de seguridad lo prueba la matriz)")
    void getContributors_student_returns403() throws Exception {
        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(goalQueryService);
        verifyNoInteractions(courseMarketAvailabilityService);
        verify(courseMembershipService, never()).requireStudent(any(), any());
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - 403 para un docente de otro curso")
    void getContributors_professorOfAnotherCourse_returns403() throws Exception {
        doThrow(new ProfessorNotAssignedToCourseException("Docente no asignado"))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());

        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/professor-not-assigned"));

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - 403 cuando el mercado del curso esta deshabilitado")
    void getContributors_marketDisabled_returns403() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);

        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(goalQueryService);
        verify(courseMembershipService, never()).requireCourseStaff(any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - 400 cuando falta el header X-User-Id")
    void getContributors_missingUserId_returns400() throws Exception {
        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/missing-header"));

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - 403 cuando X-User-Id esta en blanco")
    void getContributors_blankUserId_returns403() throws Exception {
        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, "   ")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal("   ", "ROLE_PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/professor-not-assigned"));

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - 404 para una meta inexistente")
    void getContributors_missingGoal_returns404() throws Exception {
        when(goalQueryService.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenThrow(new GoalNotFoundException("no existe"));

        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath(TYPE).value("https://tpi.utn.frc/errors/goal-not-found"));
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors - Cursos no disponible: 200 con non_contributors_available false")
    void getContributors_courseUnavailable_returns200WithFlagFalse() throws Exception {
        when(goalQueryService.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .thenReturn(contributors(GoalContributionMode.FREE, true, false));

        mockMvc.perform(get(CONTRIBUTORS_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.non_contributors_available").value(false))
                .andExpect(jsonPath("$.non_contributors").isEmpty())
                .andExpect(jsonPath("$.contributors[0].student_id").value("s-1"));
    }
    private static GoalContributorsSummaryDto contributorsSummary() {
        return GoalContributorsSummaryDto.builder()
                .goalId(GOAL_ID)
                .contributors(List.of(GoalContributorSummaryDto.builder()
                        .displayName("Ana Pérez")
                        .amount(new BigDecimal("100.00"))
                        .isMe(true)
                        .contributedAt(java.time.LocalDateTime.parse("2026-11-10T10:00:00"))
                        .build()))
                .build();
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors/summary - 200 para un alumno inscripto, con nombre y monto y sin ids")
    void getContributorsSummary_student_returnsNamesAndAmounts() throws Exception {
        when(goalQueryService.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID, true))
                .thenReturn(contributorsSummary());

        mockMvc.perform(get(SUMMARY_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goal_id").value(10))
                .andExpect(jsonPath("$.contributors[0].display_name").value("Ana Pérez"))
                .andExpect(jsonPath("$.contributors[0].amount").value(100.00))
                .andExpect(jsonPath("$.contributors[0].is_me").value(true))
                .andExpect(jsonPath("$.contributors[0].contributed_at").value("2026-11-10T10:00:00"))
                .andExpect(jsonPath("$.contributors[0].student_id").doesNotExist())
                .andExpect(jsonPath("$.contributors[0].status").doesNotExist());

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, STUDENT_ID);
        verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors/summary - 200 para el docente asignado, con la vista de docente")
    void getContributorsSummary_professor_usesProfessorView() throws Exception {
        when(goalQueryService.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, PROFESSOR_ID,
                false)).thenReturn(contributorsSummary());

        mockMvc.perform(get(SUMMARY_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(PROFESSOR_ID, "ROLE_PROFESSOR")))
                .andExpect(status().isOk());

        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID),
                eq(CourseAccessLevel.READ), any());
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors/summary - 403 para un alumno que no esta inscripto")
    void getContributorsSummary_notEnrolled_returns403() throws Exception {
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);

        mockMvc.perform(get(SUMMARY_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(goalQueryService);
    }

    @Test
    @DisplayName("GET /goals/{id}/contributors/summary - 404 cuando la meta no existe o es un borrador")
    void getContributorsSummary_missingGoal_returns404() throws Exception {
        when(goalQueryService.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID, true))
                .thenThrow(new GoalNotFoundException("no existe"));

        mockMvc.perform(get(SUMMARY_URL, COURSE_ID, GOAL_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .principal(principal(STUDENT_ID, "ROLE_STUDENT")))
                .andExpect(status().isNotFound());
    }
}
