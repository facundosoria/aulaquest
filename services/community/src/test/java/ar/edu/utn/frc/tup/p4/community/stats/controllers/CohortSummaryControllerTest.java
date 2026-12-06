package ar.edu.utn.frc.tup.p4.community.stats.controllers;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortSummaryResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.CohortSummaryService;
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
 * Web slice tests for {@link CohortSummaryController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        CohortSummaryControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        CohortSummaryController.class
})
class CohortSummaryControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Autowired
    private CohortSummaryService summaryService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        CohortSummaryService cohortSummaryService() {
            return mock(CohortSummaryService.class);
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
        reset(summaryService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/summary returns 200 with public cohort summary")
    void getSummaryReturnsOk() throws Exception {
        final CohortSummaryResponse response = new CohortSummaryResponse(
                COHORT_ID, 30L, 15L, 2L, 450.0, 10L
        );

        when(summaryService.summary(eq(COHORT_ID), eq(PRINCIPAL))).thenReturn(response);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/summary", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(COHORT_ID.toString()))
                .andExpect(jsonPath("$.posts").value(30))
                .andExpect(jsonPath("$.participants").value(15))
                .andExpect(jsonPath("$.questions_unanswered").value(2))
                .andExpect(jsonPath("$.median_first_response_seconds").value(450.0))
                .andExpect(jsonPath("$.active_participants_7d").value(10));

        verify(summaryService).summary(COHORT_ID, PRINCIPAL);
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/summary handles null median when sample is too small")
    void getSummaryHandlesNullMedian() throws Exception {
        final CohortSummaryResponse response = new CohortSummaryResponse(
                COHORT_ID, 5L, 2L, 5L, null, 2L
        );

        when(summaryService.summary(eq(COHORT_ID), eq(PRINCIPAL))).thenReturn(response);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/summary", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts").value(5))
                .andExpect(jsonPath("$.median_first_response_seconds").doesNotExist());
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/summary returns 403 when user is not a member of the cohort")
    void getSummaryReturnsForbiddenWhenNotMember() throws Exception {
        when(summaryService.summary(eq(COHORT_ID), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Usuario sin membresia en la cohorte"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/summary", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/summary returns 404 when cohort does not exist")
    void getSummaryReturnsNotFoundWhenCohortMissing() throws Exception {
        when(summaryService.summary(eq(COHORT_ID), eq(PRINCIPAL)))
                .thenThrow(CommunityException.notFound("Cohorte no encontrada"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/summary", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }
}
