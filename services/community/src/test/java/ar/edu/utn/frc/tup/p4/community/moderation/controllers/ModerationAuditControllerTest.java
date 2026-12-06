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

import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditQueryService;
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
 * Web slice tests for {@link ModerationAuditController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        ModerationAuditControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        ModerationAuditController.class
})
class ModerationAuditControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID MODERATOR_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(MODERATOR_ID, Set.of("PROFESSOR"));

    @Autowired
    private ModerationAuditQueryService queryService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        ModerationAuditQueryService moderationAuditQueryService() {
            return mock(ModerationAuditQueryService.class);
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
        reset(queryService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/moderation-audit returns 200 with page payload")
    void listAuditReturns200WithPayload() throws Exception {
        final ModerationAuditItemResponse item = new ModerationAuditItemResponse(
                UUID.randomUUID(), MODERATOR_ID, "Prof. Snape", "PROFESSOR",
                false, "HIDE", "POST", TARGET_ID, POST_ID, "How do I reverse a list?", "Inappropriate tone",
                "{}", Instant.parse("2026-10-31T10:15:30Z")
        );
        final ModerationAuditPageResponse expectedPage = new ModerationAuditPageResponse(
                List.of(item), 0, 20, 1L
        );

        when(queryService.list(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(expectedPage);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/moderation-audit", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].moderator_user_id").value(MODERATOR_ID.toString()))
                .andExpect(jsonPath("$.items[0].moderator_display_name").value("Prof. Snape"))
                .andExpect(jsonPath("$.items[0].action").value("HIDE"))
                .andExpect(jsonPath("$.items[0].target_type").value("POST"))
                .andExpect(jsonPath("$.items[0].target_post_id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.items[0].target_excerpt").value("How do I reverse a list?"))
                .andExpect(jsonPath("$.items[0].reason").value("Inappropriate tone"));

        verify(queryService).list(eq(COHORT_ID), any(), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/moderation-audit binds query filters correctly")
    void listAuditBindsQueryParameters() throws Exception {
        final ModerationAuditPageResponse emptyPage = new ModerationAuditPageResponse(
                List.of(), 1, 10, 0L
        );

        when(queryService.list(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(emptyPage);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/moderation-audit", COHORT_ID)
                        .param("action", "HIDE")
                        .param("target_type", "POST")
                        .param("moderator_user_id", MODERATOR_ID.toString())
                        .param("page", "1")
                        .param("size", "10")
                        .param("search", "spam")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10));

        verify(queryService).list(eq(COHORT_ID), argThat(req ->
                "HIDE".equals(req.action())
                        && "POST".equals(req.targetType())
                        && MODERATOR_ID.equals(req.moderatorUserId())
                        && Integer.valueOf(1).equals(req.page())
                        && Integer.valueOf(10).equals(req.size())
                        && "spam".equals(req.search())
        ), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/moderation-audit returns 404 when cohort does not exist")
    void listAuditReturns404WhenCohortNotFound() throws Exception {
        when(queryService.list(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.notFound("Cohorte no encontrada"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/moderation-audit", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/moderation-audit returns 403 when user lacks permission")
    void listAuditReturns403WhenForbidden() throws Exception {
        when(queryService.list(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("El usuario no tiene permiso para ver la auditoria"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/moderation-audit", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/moderation-audit returns 422 when pagination size exceeds 50")
    void listAuditReturns422WhenSizeExceedsMaximum() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/moderation-audit", COHORT_ID)
                        .param("size", "51")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }
}
