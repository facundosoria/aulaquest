package ar.edu.utn.frc.tup.p4.community.moderation.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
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
 * Web slice tests for {@link ContentRevisionController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        ContentRevisionControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        ContentRevisionController.class
})
class ContentRevisionControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final UUID EDITOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(EDITOR_ID, Set.of("PROFESSOR"));

    @Autowired
    private ContentRevisionService revisionService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        ContentRevisionService contentRevisionService() {
            return mock(ContentRevisionService.class);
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
        reset(revisionService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions returns 200 with revisions page")
    void listRevisionsReturns200WithPage() throws Exception {
        final ContentRevisionItemResponse item = new ContentRevisionItemResponse(
                UUID.randomUUID(), "POST", TARGET_ID,
                "Old Title", "Old Content Body", EDITOR_ID,
                Instant.parse("2026-10-31T08:00:00Z")
        );
        final ContentRevisionPageResponse expectedPage = new ContentRevisionPageResponse(
                List.of(item), 0, 20, 1L
        );

        when(revisionService.list(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(expectedPage);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_type", "POST")
                        .param("target_id", TARGET_ID.toString())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].target_type").value("POST"))
                .andExpect(jsonPath("$.items[0].target_id").value(TARGET_ID.toString()))
                .andExpect(jsonPath("$.items[0].previous_title").value("Old Title"))
                .andExpect(jsonPath("$.items[0].previous_content").value("Old Content Body"))
                .andExpect(jsonPath("$.items[0].editor_user_id").value(EDITOR_ID.toString()));

        verify(revisionService).list(eq(COHORT_ID), argThat(req ->
                "POST".equals(req.targetType()) && TARGET_ID.equals(req.targetId())
        ), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions binds answer target type and custom page size")
    void listRevisionsBindsAnswerTargetAndCustomPagination() throws Exception {
        final ContentRevisionPageResponse emptyPage = new ContentRevisionPageResponse(
                List.of(), 2, 5, 12L
        );

        when(revisionService.list(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(emptyPage);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_type", "ANSWER")
                        .param("target_id", TARGET_ID.toString())
                        .param("page", "2")
                        .param("size", "5")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.total").value(12));

        verify(revisionService).list(eq(COHORT_ID), argThat(req ->
                "ANSWER".equals(req.targetType())
                        && TARGET_ID.equals(req.targetId())
                        && Integer.valueOf(2).equals(req.page())
                        && Integer.valueOf(5).equals(req.size())
        ), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions returns 422 when target_type is missing")
    void listRevisionsReturns422WhenTargetTypeMissing() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_id", TARGET_ID.toString())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("target_type"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions returns 422 when target_type is invalid")
    void listRevisionsReturns422WhenTargetTypeInvalid() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_type", "UNKNOWN")
                        .param("target_id", TARGET_ID.toString())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("target_type"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions returns 403 when forbidden")
    void listRevisionsReturns403WhenForbidden() throws Exception {
        when(revisionService.list(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Sin permisos para ver el historial de revision"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_type", "COMMENT")
                        .param("target_id", TARGET_ID.toString())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions returns 404 when cohort not found")
    void listRevisionsReturns404WhenCohortNotFound() throws Exception {
        when(revisionService.list(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.notFound("Cohorte no encontrada"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_type", "POST")
                        .param("target_id", TARGET_ID.toString())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions returns 422 when target_id is missing")
    void listRevisionsReturns422WhenTargetIdMissing() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_type", "POST")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("target_id"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/content-revisions returns 422 when size exceeds maximum allowed")
    void listRevisionsReturns422WhenSizeExceedsMaximum() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/content-revisions", COHORT_ID)
                        .param("target_type", "POST")
                        .param("target_id", TARGET_ID.toString())
                        .param("size", "51")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }
}
