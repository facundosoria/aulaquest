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
import ar.edu.utn.frc.tup.p4.community.stats.dtos.GlobalStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.services.GlobalStatsService;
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
 * Web slice tests for {@link GlobalStatsController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        GlobalStatsControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        GlobalStatsController.class
})
class GlobalStatsControllerTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(USER_ID, Set.of("GESTOR"));

    @Autowired
    private GlobalStatsService globalStatsService;

    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        GlobalStatsService globalStatsService() {
            return mock(GlobalStatsService.class);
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
        reset(globalStatsService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /api/community/stats/global returns 200 with global metrics")
    void getGlobalStatsReturnsOk() throws Exception {
        final GlobalStatsResponse response = new GlobalStatsResponse(
                "OK", Instant.parse("2026-10-31T10:00:00Z"),
                120L, 80L, 5L, 200L, 40L, 3L, 95L, 8L
        );

        when(globalStatsService.globalStats(eq(PRINCIPAL))).thenReturn(response);

        mockMvc.perform(get("/api/community/stats/global")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.posts").value(120))
                .andExpect(jsonPath("$.questions").value(80))
                .andExpect(jsonPath("$.questions_unanswered").value(5))
                .andExpect(jsonPath("$.answers").value(200))
                .andExpect(jsonPath("$.answers_validated_by_teacher").value(40))
                .andExpect(jsonPath("$.open_reports").value(3))
                .andExpect(jsonPath("$.active_participants_7d").value(95))
                .andExpect(jsonPath("$.cohorts_with_activity_7d").value(8));

        verify(globalStatsService).globalStats(PRINCIPAL);
    }

    @Test
    @DisplayName("GET /api/community/stats/global returns 200 with NO_DATA status")
    void getGlobalStatsReturnsNoDataStatus() throws Exception {
        final GlobalStatsResponse response = new GlobalStatsResponse(
                "NO_DATA", Instant.parse("2026-10-31T10:00:00Z"),
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L
        );

        when(globalStatsService.globalStats(eq(PRINCIPAL))).thenReturn(response);

        mockMvc.perform(get("/api/community/stats/global")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_DATA"))
                .andExpect(jsonPath("$.posts").value(0));
    }

    @Test
    @DisplayName("GET /api/community/stats/global returns 403 when user lacks permission")
    void getGlobalStatsReturnsForbidden() throws Exception {
        when(globalStatsService.globalStats(eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Sin acceso a las estadisticas globales"));

        mockMvc.perform(get("/api/community/stats/global")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
    }

    @Test
    @DisplayName("GET /api/community/stats/global returns 404 when organization is not found")
    void getGlobalStatsReturnsNotFound() throws Exception {
        when(globalStatsService.globalStats(eq(PRINCIPAL)))
                .thenThrow(CommunityException.notFound("Organizacion no encontrada"));

        mockMvc.perform(get("/api/community/stats/global")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }
}
