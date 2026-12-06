package ar.edu.utn.frc.tup.p4.community.cohorts.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorAssignmentResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortModeratorService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

@SpringJUnitWebConfig(classes = {
        CohortModeratorControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        CohortModeratorController.class
})
class CohortModeratorControllerTest {

    private static final String BASE = "/api/community/cohorts/{cohortId}/moderators";
    private static final String PROBLEM_BASE = "https://tpi.utn.frc/errors/";
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("PROFESSOR"));

    @Autowired
    private CohortModeratorService moderatorService;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        CohortModeratorService moderatorService() {
            return mock(CohortModeratorService.class);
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
        reset(moderatorService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private static ModeratorAssignmentResponse response(final boolean active) {
        return new ModeratorAssignmentResponse(UUID.randomUUID(), STUDENT_ID, USER_ID,
                Instant.parse("2026-03-01T10:00:00Z"), null, null, null, "Ayuda mucho", null, active,
                List.of(), "Ana Perez", "Prof. Rodriguez", null);
    }

    @Test
    @DisplayName("GET /moderators responde 200 con la lista en snake_case")
    void listReturns200WithSnakeCaseItems() throws Exception {
        final ModeratorAssignmentResponse item = response(true);
        when(moderatorService.list(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenReturn(new ModeratorPageResponse(List.of(item), 0, 10, 1, List.of(STUDENT_ID)));

        mockMvc.perform(get(BASE, COHORT_ID).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.active_student_ids[0]").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.items[0].id").value(item.id().toString()))
                .andExpect(jsonPath("$.items[0].student_user_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.items[0].assigned_by_user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.items[0].assigned_at").exists())
                .andExpect(jsonPath("$.items[0].revoked_at").value((Object) null))
                .andExpect(jsonPath("$.items[0].student_name").value("Ana Perez"))
                .andExpect(jsonPath("$.items[0].assigned_by_name").value("Prof. Rodriguez"))
                .andExpect(jsonPath("$.items[0].reason").value("Ayuda mucho"))
                .andExpect(jsonPath("$.items[0].active").value(true));
    }

    @Test
    @DisplayName("GET /moderators lee el estado, la búsqueda, el orden y la página de la URL")
    void listBindsTheQueryParameters() throws Exception {
        when(moderatorService.list(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenReturn(new ModeratorPageResponse(List.of(), 2, 5, 0, List.of()));

        mockMvc.perform(get(BASE, COHORT_ID).param("status", "REVOKED").param("search", "ana")
                        .param("sort", "STUDENT").param("direction", "ASC").param("page", "2").param("size", "5"))
                .andExpect(status().isOk());

        verify(moderatorService).list(eq(COHORT_ID), eq(new ModeratorListRequest(ModeratorListRequest.Status.REVOKED,
                2, 5, "ana", ModeratorListRequest.Sort.STUDENT, ModeratorListRequest.Direction.ASC)), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("GET /moderators rechaza un tamaño de página fuera de rango con 422")
    void listRejectsAPageSizeOutOfRange() throws Exception {
        mockMvc.perform(get(BASE, COHORT_ID).param("size", "51"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("GET /moderators con rol PROFESSOR_READ_ONLY responde 403 access-denied")
    void listWithoutPermissionReturns403() throws Exception {
        when(moderatorService.list(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Your cohort role does not allow this action"));

        mockMvc.perform(get(BASE, COHORT_ID).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "access-denied"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("POST /moderators responde 201 y delega el cuerpo con el principal")
    void assignReturns201() throws Exception {
        final ModeratorAssignmentResponse created = response(true);
        when(moderatorService.assign(eq(COHORT_ID), any(), eq(PRINCIPAL))).thenReturn(created);
        final String expiresAt = Instant.now().plus(30, ChronoUnit.DAYS).toString();

        mockMvc.perform(post(BASE, COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_user_id\":\"" + STUDENT_ID + "\",\"reason\":\"Ayuda mucho\","
                                + "\"expires_at\":\"" + expiresAt + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(created.id().toString()))
                .andExpect(jsonPath("$.student_user_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    @DisplayName("POST /moderators sin student_user_id responde 422 validation-failed")
    void assignWithoutStudentReturns422() throws Exception {
        mockMvc.perform(post(BASE, COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Ayuda mucho\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("student_user_id"));
        verifyNoInteractions(moderatorService);
    }

    @Test
    @DisplayName("POST /moderators con expires_at en el pasado responde 422 validation-failed")
    void assignWithPastExpiryReturns422() throws Exception {
        mockMvc.perform(post(BASE, COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_user_id\":\"" + STUDENT_ID + "\","
                                + "\"expires_at\":\"2020-01-01T00:00:00Z\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("expires_at"));
        verifyNoInteractions(moderatorService);
    }

    @Test
    @DisplayName("POST /moderators con reason de mas de 1000 caracteres responde 422 validation-failed")
    void assignWithOversizedReasonReturns422() throws Exception {
        mockMvc.perform(post(BASE, COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_user_id\":\"" + STUDENT_ID + "\",\"reason\":\"" + "x".repeat(1001)
                                + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }

    @Test
    @DisplayName("POST /moderators con un usuario que no es alumno responde 422 validation-failed")
    void assignNonStudentReturns422() throws Exception {
        when(moderatorService.assign(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.validationFailed("El usuario indicado no es alumno de la cohorte"));

        mockMvc.perform(post(BASE, COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_user_id\":\"" + STUDENT_ID + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "validation-failed"));
    }

    @Test
    @DisplayName("POST /moderators duplicado responde 409 conflict")
    void assignDuplicateReturns409() throws Exception {
        when(moderatorService.assign(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.conflict("El alumno ya es moderador vigente de la cohorte"));

        mockMvc.perform(post(BASE, COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_user_id\":\"" + STUDENT_ID + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "conflict"));
    }

    @Test
    @DisplayName("POST /moderators sin permiso responde 403 access-denied")
    void assignWithoutPermissionReturns403() throws Exception {
        when(moderatorService.assign(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Your cohort role does not allow this action"));

        mockMvc.perform(post(BASE, COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_user_id\":\"" + STUDENT_ID + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "access-denied"));
    }

    @Test
    @DisplayName("DELETE /moderators/{studentUserId} responde 204 y delega el motivo")
    void revokeReturns204() throws Exception {
        mockMvc.perform(delete(BASE + "/{studentUserId}", COHORT_ID, STUDENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revocation_reason\":\"Ya no colabora\"}"))
                .andExpect(status().isNoContent());
        verify(moderatorService).revoke(eq(COHORT_ID), eq(STUDENT_ID), any(), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("DELETE /moderators/{studentUserId} sin revocation_reason responde 422 validation-failed")
    void revokeWithoutReasonReturns422() throws Exception {
        mockMvc.perform(delete(BASE + "/{studentUserId}", COHORT_ID, STUDENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revocation_reason\":\"   \"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("revocation_reason"));
        verifyNoInteractions(moderatorService);
    }

    @Test
    @DisplayName("DELETE /moderators/{studentUserId} sin asignacion vigente responde 404 not-found")
    void revokeWithoutActiveAssignmentReturns404() throws Exception {
        doThrow(CommunityException.notFound("El alumno no tiene una designacion de moderador vigente"))
                .when(moderatorService).revoke(eq(COHORT_ID), eq(STUDENT_ID), any(), eq(PRINCIPAL));

        mockMvc.perform(delete(BASE + "/{studentUserId}", COHORT_ID, STUDENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revocation_reason\":\"Ya no colabora\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "not-found"));
    }

    @Test
    @DisplayName("DELETE /moderators/{studentUserId} sin permiso responde 403 access-denied")
    void revokeWithoutPermissionReturns403() throws Exception {
        doThrow(CommunityException.accessDenied("Your cohort role does not allow this action"))
                .when(moderatorService).revoke(eq(COHORT_ID), eq(STUDENT_ID), any(), eq(PRINCIPAL));

        mockMvc.perform(delete(BASE + "/{studentUserId}", COHORT_ID, STUDENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revocation_reason\":\"Ya no colabora\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "access-denied"));
    }
}
