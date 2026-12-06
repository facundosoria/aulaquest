package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseCatalogSummaryService;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer tests for {@link CourseCatalogSummaryController}.
 */
@ExtendWith(MockitoExtension.class)
class CourseCatalogSummaryControllerTest {

    private static final String URL = "/api/market/courses/catalog/summary";

    @Mock
    private CourseCatalogSummaryService catalogManageService;

    @InjectMocks
    private CourseCatalogSummaryController controller;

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
    @DisplayName("GET /courses/catalog/summary - 200 con un resumen por cohorte, acepta ids separados por coma")
    void shouldReturnSummariesForCommaSeparatedIds() throws Exception {
        when(catalogManageService.getCatalogSummaries(eq(TestOrganizations.ORG_A), eq(List.of("COURSE_A", "COURSE_B")), eq("201"),
                eq(Set.of(UserRole.PROFESSOR))))
                .thenReturn(List.of(
                        CourseCatalogSummaryDto.builder().courseId("COURSE_A").activeOffers(3).inactiveOffers(1)
                                .lastUpdatedAt(LocalDateTime.of(2026, 9, 22, 12, 0)).build(),
                        CourseCatalogSummaryDto.builder().courseId("COURSE_B").build()
                ));

        mockMvc.perform(get(URL)
                        .param("courseIds", "COURSE_A,COURSE_B")
                        .header("X-User-Id", "201")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(principal("201", "ROLE_PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].course_id").value("COURSE_A"))
                .andExpect(jsonPath("$[0].active_offers").value(3))
                .andExpect(jsonPath("$[0].inactive_offers").value(1))
                .andExpect(jsonPath("$[0].last_updated_at").value("2026-09-22T12:00:00"))
                .andExpect(jsonPath("$[1].active_offers").value(0))
                .andExpect(jsonPath("$[1].last_updated_at").doesNotExist());
    }

    @Test
    @DisplayName("US-5214 T05: GET /courses/catalog/summary - los roles salen del principal, no de X-User-Roles ni X-Roles")
    void shouldUsePrincipalRolesNotHeaders() throws Exception {
        when(catalogManageService.getCatalogSummaries(eq(TestOrganizations.ORG_A), eq(List.of("COURSE_A")), eq("svc-caller"),
                eq(Set.of(UserRole.MS))))
                .thenReturn(List.of());

        mockMvc.perform(get(URL)
                        .param("courseIds", "COURSE_A")
                        .header("X-User-Id", "svc-caller")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header("X-Roles", "ROLE_ADMIN")
                        .principal(principal("svc", "ROLE_MS", "market.catalog.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("US-5214 T05: GET /courses/catalog/summary - 400 missing-header sin X-User-Id")
    void shouldReturnMissingHeaderWithoutUserId() throws Exception {
        mockMvc.perform(get(URL)
                        .param("courseIds", "COURSE_A")
                        .principal(principal("svc", "ROLE_MS")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(catalogManageService);
    }

    @Test
    @DisplayName("GET /courses/catalog/summary - 400 validation-error si falta courseIds")
    void shouldReturnBadRequestWhenCourseIdsIsMissing() throws Exception {
        mockMvc.perform(get(URL).header("X-User-Id", "1").header("X-Organization-Id", TestOrganizations.ORG_A.toString()).principal(principal("1", "ROLE_ADMIN")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /courses/catalog/summary - 400 si el servicio rechaza la lista de ids")
    void shouldReturnBadRequestWhenServiceRejectsIds() throws Exception {
        when(catalogManageService.getCatalogSummaries(eq(TestOrganizations.ORG_A), anyList(), any(), any()))
                .thenThrow(new InvalidRequestException("courseIds", "No se pueden resumir más de 50 cursos por solicitud.",
                        MarketErrorCode.VALIDATION_TOO_LONG, Map.of("max", 50)));

        mockMvc.perform(get(URL).param("courseIds", "COURSE_A")
                        .header("X-User-Id", "1")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString()).principal(principal("1", "ROLE_ADMIN")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /courses/catalog/summary - 403 professor-not-assigned si el rol no gestiona vitrinas")
    void shouldReturnForbiddenWhenRoleCannotManage() throws Exception {
        when(catalogManageService.getCatalogSummaries(eq(TestOrganizations.ORG_A), anyList(), any(), any()))
                .thenThrow(new ProfessorNotAssignedToCourseException("Usuario no posee rol de docente"));

        mockMvc.perform(get(URL).param("courseIds", "COURSE_A")
                        .header("X-User-Id", "9")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString()).principal(principal("9", "ROLE_STUDENT")))
                .andExpect(status().isForbidden());
    }

    private static Authentication principal(String name, String... authorities) {
        return new UsernamePasswordAuthenticationToken(name, null, AuthorityUtils.createAuthorityList(authorities));
    }
}
