package ar.edu.utn.frc.tup.p4.community.cohorts.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityDetailResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunitySummaryResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.AdminCommunityService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Unit tests for AdminCommunityController verifying web layer validation and serialization.
 */
@SpringJUnitWebConfig(classes = {
        AdminCommunityControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        AdminCommunityController.class
})
class AdminCommunityControllerTest {

    private static final String BASE = "/api/community/admin/communities";
    private static final UUID ORG_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID COMMUNITY_ID = UUID.randomUUID();
    private static final UUID COURSE_BASE_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of("ADMIN"));

    @Autowired
    private AdminCommunityService adminCommunityService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        AdminCommunityService adminCommunityService() {
            return mock(AdminCommunityService.class);
        }

        @Override
        public void addArgumentResolvers(final List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(final MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
                }

                @Override
                public Object resolveArgument(final MethodParameter parameter,
                                              final ModelAndViewContainer mavContainer,
                                              final NativeWebRequest webRequest,
                                              final WebDataBinderFactory binderFactory) {
                    return PRINCIPAL;
                }
            });
        }
    }

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        reset(adminCommunityService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /admin/communities with default parameters returns 200 OK")
    void listDefaultParametersReturnsOk() throws Exception {
        final AdminCommunitySummaryResponse item = new AdminCommunitySummaryResponse(
                COMMUNITY_ID, COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad 1", "ACTIVE",
                Instant.now(), null, 10L, 5L, 1L, 0L, 3L
        );
        final AdminCommunityPageResponse page = new AdminCommunityPageResponse(List.of(item), 0, 10, 1L);
        when(adminCommunityService.list(any(AdminCommunityListRequest.class), eq(PRINCIPAL))).thenReturn(page);

        mockMvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Comunidad 1"))
                .andExpect(jsonPath("$.items[0].posts_count").value(10))
                .andExpect(jsonPath("$.items[0].questions_count").value(5));
    }

    @Test
    @DisplayName("GET /admin/communities with valid custom filters returns 200 OK")
    void listCustomFiltersReturnsOk() throws Exception {
        final AdminCommunityPageResponse emptyPage = new AdminCommunityPageResponse(List.of(), 1, 5, 0L);
        when(adminCommunityService.list(any(AdminCommunityListRequest.class), eq(PRINCIPAL))).thenReturn(emptyPage);

        mockMvc.perform(get(BASE)
                        .param("status", "ACTIVE")
                        .param("search", "Java")
                        .param("page", "1")
                        .param("size", "5")
                        .param("sort", "NAME")
                        .param("direction", "ASC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5));
    }

    @Test
    @DisplayName("GET /admin/communities with negative page returns 422")
    void listNegativePageReturns422() throws Exception {
        mockMvc.perform(get(BASE).param("page", "-1"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("GET /admin/communities with oversized page size returns 422")
    void listOversizedPageSizeReturns422() throws Exception {
        mockMvc.perform(get(BASE).param("size", "51"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("GET /admin/communities with search exceeding 200 chars returns 422")
    void listSearchTooLongReturns422() throws Exception {
        mockMvc.perform(get(BASE).param("search", "a".repeat(201)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("GET /admin/communities/{cohortId} returns 200 OK with full details")
    void getCommunityReturnsOk() throws Exception {
        final AdminCommunityDetailResponse detail = new AdminCommunityDetailResponse(
                COMMUNITY_ID, COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad 1", "ACTIVE",
                Instant.now(), null, "#123456", 20L, 10L, 2L, 1L, 8L,
                1200.0, 80.0, 5L
        );
        when(adminCommunityService.get(COHORT_ID, PRINCIPAL)).thenReturn(detail);

        mockMvc.perform(get(BASE + "/{cohortId}", COHORT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(COHORT_ID.toString()))
                .andExpect(jsonPath("$.name").value("Comunidad 1"))
                .andExpect(jsonPath("$.cohort_color").value("#123456"))
                .andExpect(jsonPath("$.posts_count").value(20))
                .andExpect(jsonPath("$.median_first_response_seconds").value(1200.0))
                .andExpect(jsonPath("$.questions_resolved_pct").value(80.0))
                .andExpect(jsonPath("$.answers_validated_by_teacher").value(5));
    }

    @Test
    @DisplayName("GET /admin/communities/{cohortId} when not found returns 404")
    void getCommunityNotFoundReturns404() throws Exception {
        when(adminCommunityService.get(COHORT_ID, PRINCIPAL))
                .thenThrow(CommunityException.notFound("Resource not found"));

        mockMvc.perform(get(BASE + "/{cohortId}", COHORT_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    @DisplayName("PATCH /admin/communities/{cohortId}/status with valid payload archives community")
    void updateStatusValidReturnsOk() throws Exception {
        final AdminCommunityDetailResponse updated = new AdminCommunityDetailResponse(
                COMMUNITY_ID, COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad 1", "READ_ONLY",
                Instant.now(), Instant.now(), null, 20L, 10L, 2L, 0L, 8L,
                null, null, 0L
        );
        when(adminCommunityService.updateStatus(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(updated);

        final String body = """
                {
                    "status": "READ_ONLY",
                    "reason": "Cierre de cursada"
                }
                """;

        mockMvc.perform(patch(BASE + "/{cohortId}/status", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ_ONLY"));

        verify(adminCommunityService).updateStatus(eq(COHORT_ID), any(), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("PATCH /admin/communities/{cohortId}/status with invalid status returns 422")
    void updateStatusInvalidStatusReturns422() throws Exception {
        final String body = """
                {
                    "status": "DELETED",
                    "reason": "Cierre de cursada"
                }
                """;

        mockMvc.perform(patch(BASE + "/{cohortId}/status", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("PATCH /admin/communities/{cohortId}/status with blank reason returns 422")
    void updateStatusBlankReasonReturns422() throws Exception {
        final String body = """
                {
                    "status": "READ_ONLY",
                    "reason": "   "
                }
                """;

        mockMvc.perform(patch(BASE + "/{cohortId}/status", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("PATCH /admin/communities/{cohortId}/status with short reason returns 422")
    void updateStatusShortReasonReturns422() throws Exception {
        final String body = """
                {
                    "status": "READ_ONLY",
                    "reason": "ab"
                }
                """;

        mockMvc.perform(patch(BASE + "/{cohortId}/status", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("PATCH /admin/communities/{cohortId}/status already in target status returns 409")
    void updateStatusAlreadyInStatusReturns409() throws Exception {
        when(adminCommunityService.updateStatus(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.conflict("La comunidad ya se encuentra en estado READ_ONLY"));

        final String body = """
                {
                    "status": "READ_ONLY",
                    "reason": "Intento duplicado"
                }
                """;

        mockMvc.perform(patch(BASE + "/{cohortId}/status", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("POST /admin/communities/{cohortId}/reprovision with reason returns 200 OK")
    void reprovisionWithReasonReturnsOk() throws Exception {
        final AdminCommunityDetailResponse response = new AdminCommunityDetailResponse(
                COMMUNITY_ID, COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Sincronizada", "ACTIVE",
                Instant.now(), null, null, 0L, 0L, 0L, 0L, 0L,
                null, null, 0L
        );
        when(adminCommunityService.reprovision(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(response);

        final String body = """
                {
                    "reason": "Sincronizacion de datos"
                }
                """;

        mockMvc.perform(post(BASE + "/{cohortId}/reprovision", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Comunidad Sincronizada"));

        verify(adminCommunityService).reprovision(eq(COHORT_ID), any(), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /admin/communities/{cohortId}/reprovision with empty body returns 200 OK")
    void reprovisionEmptyBodyReturnsOk() throws Exception {
        final AdminCommunityDetailResponse response = new AdminCommunityDetailResponse(
                COMMUNITY_ID, COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Sincronizada", "ACTIVE",
                Instant.now(), null, null, 0L, 0L, 0L, 0L, 0L,
                null, null, 0L
        );
        when(adminCommunityService.reprovision(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(response);

        mockMvc.perform(post(BASE + "/{cohortId}/reprovision", COHORT_ID))
                .andExpect(status().isOk());

        verify(adminCommunityService).reprovision(eq(COHORT_ID), any(), eq(PRINCIPAL));
    }
}
