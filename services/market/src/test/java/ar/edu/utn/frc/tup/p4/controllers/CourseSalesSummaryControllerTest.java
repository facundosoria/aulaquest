package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.FailureCountDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.OfferSalesDto;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseSalesSummaryService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer tests for {@link CourseSalesSummaryController}.
 */
@ExtendWith(MockitoExtension.class)
class CourseSalesSummaryControllerTest {

    private static final String URL = "/api/market/courses/COURSE_A/sales/summary";
    private static final Set<UserRole> PROFESSOR = Set.of(UserRole.PROFESSOR);

    @Mock
    private CourseSalesSummaryService salesSummaryService;

    @InjectMocks
    private CourseSalesSummaryController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setMessageConverters(RestWire.converter())
                .build();
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/summary - 200 con el resumen en snake_case y las fechas pedidas")
    void shouldReturnTheSummary() throws Exception {
        when(salesSummaryService.getSalesSummary(eq(TestOrganizations.ORG_A), eq("COURSE_A"), eq(LocalDate.of(2026, 9, 1)),
                eq(LocalDate.of(2026, 9, 30)), eq("201"), eq(PROFESSOR)))
                .thenReturn(CourseSalesSummaryDto.builder()
                        .courseId("COURSE_A")
                        .from(LocalDate.of(2026, 9, 1))
                        .to(LocalDate.of(2026, 9, 30))
                        .totalCoinsSpent(new BigDecimal("850.00"))
                        .confirmedOrders(17)
                        .failedOrders(4)
                        .offers(List.of(OfferSalesDto.builder().offerId(1L).offerName("Escudo").unitsSold(12)
                                .coinsSpent(new BigDecimal("600.00")).build()))
                        .failures(List.of(FailureCountDto.builder().reason("INSUFFICIENT_FUNDS").count(3).build()))
                        .build());

        mockMvc.perform(get(URL)
                        .param("from", "2026-09-01")
                        .param("to", "2026-09-30")
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("COURSE_A"))
                .andExpect(jsonPath("$.from").value("2026-09-01"))
                .andExpect(jsonPath("$.to").value("2026-09-30"))
                .andExpect(jsonPath("$.total_coins_spent").value(850.00))
                .andExpect(jsonPath("$.confirmed_orders").value(17))
                .andExpect(jsonPath("$.failed_orders").value(4))
                .andExpect(jsonPath("$.offers[0].offer_id").value(1))
                .andExpect(jsonPath("$.offers[0].offer_name").value("Escudo"))
                .andExpect(jsonPath("$.offers[0].units_sold").value(12))
                .andExpect(jsonPath("$.offers[0].coins_spent").value(600.00))
                .andExpect(jsonPath("$.failures[0].reason").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.failures[0].count").value(3));
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/summary - un período sin compras vuelve en cero y sin fechas")
    void shouldReturnZerosForAnEmptyPeriod() throws Exception {
        when(salesSummaryService.getSalesSummary(eq(TestOrganizations.ORG_A), eq("COURSE_A"), eq(null), eq(null), eq("1"),
                eq(Set.of(UserRole.ADMIN))))
                .thenReturn(CourseSalesSummaryDto.builder().courseId("COURSE_A")
                        .totalCoinsSpent(BigDecimal.ZERO).offers(List.of()).failures(List.of()).build());

        mockMvc.perform(get(URL)
                        .header("X-User-Id", "1")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("1", "ROLE_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed_orders").value(0))
                .andExpect(jsonPath("$.failed_orders").value(0))
                .andExpect(jsonPath("$.offers.length()").value(0))
                .andExpect(jsonPath("$.failures.length()").value(0))
                .andExpect(jsonPath("$.from").doesNotExist());
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/summary - 403 professor-not-assigned si no dicta el curso")
    void shouldReturn403WhenTheProfessorDoesNotTeachTheCourse() throws Exception {
        when(salesSummaryService.getSalesSummary(eq(TestOrganizations.ORG_A), eq("COURSE_A"), eq(null), eq(null), eq("999"), eq(PROFESSOR)))
                .thenThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso COURSE_A"));

        mockMvc.perform(get(URL)
                        .header("X-User-Id", "999")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("999", "ROLE_PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/professor-not-assigned"));
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/summary - 400 si 'from' es posterior a 'to'")
    void shouldReturn400ForAnInvertedPeriod() throws Exception {
        when(salesSummaryService.getSalesSummary(eq(TestOrganizations.ORG_A), eq("COURSE_A"), eq(LocalDate.of(2026, 10, 1)),
                eq(LocalDate.of(2026, 9, 1)), eq("201"), eq(PROFESSOR)))
                .thenThrow(new InvalidRequestException("from", "La fecha 'from' no puede ser posterior a 'to'.",
                        MarketErrorCode.MARKET_DATE_RANGE_INVALID, Map.of("from", "2026-10-01", "to", "2026-09-01")));

        mockMvc.perform(get(URL)
                        .param("from", "2026-10-01")
                        .param("to", "2026-09-01")
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /courses/{id}/sales/summary - 400 si una fecha no tiene formato ISO")
    void shouldReturn400ForAMalformedDate() throws Exception {
        mockMvc.perform(get(URL)
                        .param("from", "01/09/2026")
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("US-5214 T05: GET /courses/{id}/sales/summary - 400 missing-header sin X-User-Id")
    void shouldReturnMissingHeaderWithoutUserId() throws Exception {
        mockMvc.perform(get(URL).principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(salesSummaryService);
    }

    @Test
    @DisplayName("US-5214 T05: GET /courses/{id}/sales/summary - los roles salen del principal, no de X-User-Roles")
    void shouldUsePrincipalRolesNotHeader() throws Exception {
        when(salesSummaryService.getSalesSummary(eq(TestOrganizations.ORG_A), eq("COURSE_A"), eq(null), eq(null), eq("201"), eq(PROFESSOR)))
                .thenReturn(CourseSalesSummaryDto.builder().courseId("COURSE_A")
                        .totalCoinsSpent(BigDecimal.ZERO).offers(List.of()).failures(List.of()).build());

        mockMvc.perform(get(URL)
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk());
    }

    private static Authentication principal(String name, String... authorities) {
        return new UsernamePasswordAuthenticationToken(name, null, AuthorityUtils.createAuthorityList(authorities));
    }
}
