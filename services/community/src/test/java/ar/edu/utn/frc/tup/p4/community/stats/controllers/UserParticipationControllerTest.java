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
import ar.edu.utn.frc.tup.p4.community.stats.dtos.UserParticipationResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.UserParticipationService;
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
 * Web slice tests for {@link UserParticipationController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        UserParticipationControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        UserParticipationController.class
})
class UserParticipationControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Autowired
    private UserParticipationService participationService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        UserParticipationService userParticipationService() {
            return mock(UserParticipationService.class);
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
        reset(participationService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/users/{userId}/participation returns 200 with counters")
    void getUserParticipationReturnsOk() throws Exception {
        final UserParticipationResponse response = new UserParticipationResponse(
                COHORT_ID, USER_ID, "OK", Instant.parse("2026-10-31T11:00:00Z"),
                10L, 25L, 8L, 5L
        );

        when(participationService.forUser(eq(COHORT_ID), eq(USER_ID), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/users/{userId}/participation", COHORT_ID, USER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(COHORT_ID.toString()))
                .andExpect(jsonPath("$.user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.questions_count").value(10))
                .andExpect(jsonPath("$.answers_count").value(25))
                .andExpect(jsonPath("$.answers_accepted").value(8))
                .andExpect(jsonPath("$.answers_teacher_validated").value(5));

        verify(participationService).forUser(COHORT_ID, USER_ID, PRINCIPAL);
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/me/participation delegates to forCaller and returns 200")
    void getMyParticipationReturnsOk() throws Exception {
        final UserParticipationResponse response = new UserParticipationResponse(
                COHORT_ID, USER_ID, "OK", Instant.parse("2026-10-31T11:00:00Z"),
                2L, 4L, 1L, 0L
        );

        when(participationService.forCaller(eq(COHORT_ID), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/me/participation", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions_count").value(2))
                .andExpect(jsonPath("$.answers_count").value(4));

        verify(participationService).forCaller(COHORT_ID, PRINCIPAL);
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/users/{userId}/participation returns 403 when forbidden")
    void getUserParticipationReturnsForbidden() throws Exception {
        when(participationService.forUser(eq(COHORT_ID), eq(USER_ID), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Sin permiso para leer a otro usuario"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/users/{userId}/participation", COHORT_ID, USER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
    }

    @Test
    @DisplayName("GET /cohorts/{cohortId}/users/{userId}/participation returns 404 when cohort not found")
    void getUserParticipationReturnsNotFound() throws Exception {
        when(participationService.forUser(eq(COHORT_ID), eq(USER_ID), eq(PRINCIPAL)))
                .thenThrow(CommunityException.notFound("Cohorte no encontrada"));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/users/{userId}/participation", COHORT_ID, USER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }
}
