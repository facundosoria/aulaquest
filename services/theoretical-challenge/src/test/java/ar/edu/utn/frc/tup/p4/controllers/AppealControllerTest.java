package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealDecision;
import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.PendingAppealCountResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.PendingAppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.ResolveAppealRequest;
import ar.edu.utn.frc.tup.p4.dtos.appeals.ResolvedAppealResponse;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.GradeAppealService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU122 - El borde HTTP de las apelaciones: el alumno apela y consulta las suyas, el docente lista y resuelve.
 * Cada ruta se prueba con el rol permitido y con el denegado (HU18-CA3), y los cuerpos viajan en snake_case.
 */
@SpringBootTest
class AppealControllerTest {

    private static final UUID ATTEMPT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID APPEAL = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final long VERSION = 7L;
    private static final String APPEAL_PATH = "/api/theoretical-challenge/attempts/" + ATTEMPT + "/questions/"
            + VERSION + "/appeal";
    private static final String MINE_PATH = "/api/theoretical-challenge/attempts/" + ATTEMPT + "/appeals";
    private static final String TRAY = "/api/theoretical-challenge/corrections/appeals";
    private static final String RESOLVE = TRAY + "/" + APPEAL + "/resolve";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final String REASON = "Mencione los tres conceptos";
    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private GradeAppealService appeals;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext).apply(springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final String user,
                                                    final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user).header(IdentityHeaders.USER_ROLES, role);
    }

    private static AppealResponse pendingAppeal() {
        return new AppealResponse(APPEAL, VERSION, AppealStatus.PENDING, REASON, new BigDecimal("10.00"), null, null,
                NOW, null);
    }

    @Test
    @DisplayName("HU122-CA1: el alumno apela con el id del gateway y recibe 201 en snake_case")
    void aStudentAppeals() throws Exception {
        when(appeals.appeal(TestOrganizations.PRIMARY, STUDENT, ATTEMPT, VERSION, REASON)).thenReturn(pendingAppeal());

        mockMvc.perform(as(post(APPEAL_PATH), STUDENT, "STUDENT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.appeal_id").value(APPEAL.toString()))
                .andExpect(jsonPath("$.item_version_id").value(VERSION))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.previous_points").value(10.00));
    }

    @Test
    @DisplayName("HU122-CA9: un profesor no puede apelar (403) y no se guarda nada")
    void aTeacherCannotAppeal() throws Exception {
        mockMvc.perform(as(post(APPEAL_PATH), TEACHER, "PROFESSOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isForbidden());

        verify(appeals, never()).appeal(any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    @DisplayName("HU122-CA1: sin motivo o con mas de 1000 caracteres da 400 con el campo reason")
    void anInvalidReasonIsRejected() throws Exception {
        mockMvc.perform(as(post(APPEAL_PATH), STUDENT, "STUDENT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        mockMvc.perform(as(post(APPEAL_PATH), STUDENT, "STUDENT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + "a".repeat(1001) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));

        verify(appeals, never()).appeal(any(), anyString(), any(), anyLong(), anyString());
    }

    @Test
    @DisplayName("HU122-CA2: el plazo vencido sale como 422 con su codigo")
    void anExpiredWindowIsUnprocessable() throws Exception {
        when(appeals.appeal(TestOrganizations.PRIMARY, STUDENT, ATTEMPT, VERSION, REASON)).thenThrow(
                new TheoryException(TheoryErrorCode.THEORY_APPEAL_DEADLINE_PASSED, "vencio el plazo para apelar"));

        mockMvc.perform(as(post(APPEAL_PATH), STUDENT, "STUDENT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("THEORY_APPEAL_DEADLINE_PASSED"));
    }

    @Test
    @DisplayName("HU122-CA4: el alumno consulta sus apelaciones sin cache")
    void aStudentReadsTheirAppeals() throws Exception {
        when(appeals.mine(TestOrganizations.PRIMARY, STUDENT, ATTEMPT)).thenReturn(List.of(new AppealResponse(APPEAL, VERSION,
                AppealStatus.MODIFIED, REASON, new BigDecimal("10.00"), new BigDecimal("20.00"), "Tenias razon", NOW,
                NOW)));

        mockMvc.perform(as(get(MINE_PATH), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].status").value("MODIFIED"))
                .andExpect(jsonPath("$[0].new_points").value(20.00))
                .andExpect(jsonPath("$[0].teacher_response").value("Tenias razon"));
    }

    @Test
    @DisplayName("HU122-CA5: el profesor lista sus pendientes sin datos del alumno y ve el contador")
    void aTeacherReadsTheTray() throws Exception {
        when(appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, null)).thenReturn(List.of(new PendingAppealResponse(APPEAL, UUID.randomUUID(),
                UUID.randomUUID(), "Explique", "Maximo 5 lineas", "Una respuesta", new BigDecimal("60.00"),
                new BigDecimal("10.00"), 100, REASON, NOW, null)));
        when(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, null, null)).thenReturn(new PendingAppealCountResponse(1));

        mockMvc.perform(as(get(TRAY), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].appeal_id").value(APPEAL.toString()))
                .andExpect(jsonPath("$[0].reason").value(REASON))
                .andExpect(jsonPath("$[0].student_id").doesNotExist())
                .andExpect(jsonPath("$[0].attempt_id").doesNotExist());
        mockMvc.perform(as(get(TRAY + "/count"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(1));
    }

    @Test
    @DisplayName("HU122-CA9: un alumno no puede ver la bandeja ni resolver (403)")
    void aStudentCannotUseTheTray() throws Exception {
        mockMvc.perform(as(get(TRAY), STUDENT, "STUDENT")).andExpect(status().isForbidden());
        mockMvc.perform(as(post(RESOLVE), STUDENT, "STUDENT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"UPHELD\",\"teacher_response\":\"Se mantiene\"}"))
                .andExpect(status().isForbidden());

        verify(appeals, never()).pending(any(), anyString(), any(), any());
        verify(appeals, never()).resolve(any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("HU122: el profesor consulta el contador acotado a un cuestionario")
    void aTeacherReadsTheCountFilteredByContent() throws Exception {
        final UUID contentId = UUID.randomUUID();
        when(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, contentId, null, null)).thenReturn(new PendingAppealCountResponse(2));

        mockMvc.perform(as(get(TRAY + "/count").queryParam("content_id", contentId.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(2));
    }

    @Test
    @DisplayName("HU122: el profesor consulta el contador de todas las versiones de un desafio en su curso")
    void aTeacherReadsTheCountOfAChallengeInACourse() throws Exception {
        final UUID challengeId = UUID.randomUUID();
        final UUID cohortId = UUID.randomUUID();
        when(appeals.pendingCount(TestOrganizations.PRIMARY, TEACHER, null, cohortId, challengeId))
                .thenReturn(new PendingAppealCountResponse(3));

        mockMvc.perform(as(get(TRAY + "/count").queryParam("challenge_id", challengeId.toString())
                        .queryParam("cohortId", cohortId.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(3));
    }

    @Test
    @DisplayName("HU122: el profesor lista las apelaciones de todas las versiones de un desafio en su curso")
    void aTeacherListsTheAppealsOfAChallengeInACourse() throws Exception {
        final UUID challengeId = UUID.randomUUID();
        final UUID cohortId = UUID.randomUUID();
        when(appeals.pending(TestOrganizations.PRIMARY, TEACHER, cohortId, challengeId)).thenReturn(List.of());

        mockMvc.perform(as(get(TRAY).queryParam("challenge_id", challengeId.toString())
                        .queryParam("cohortId", cohortId.toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        verify(appeals).pending(TestOrganizations.PRIMARY, TEACHER, cohortId, challengeId);
    }

    @Test
    @DisplayName("Resumen de entregas: con page y size la bandeja va paginada; sin ellos sigue siendo la lista")
    void theTrayIsPagedOnlyWhenAsked() throws Exception {
        when(appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, null)).thenReturn(List.of(
                pendingAppeal(APPEAL), pendingAppeal(UUID.randomUUID()), pendingAppeal(UUID.randomUUID())));

        mockMvc.perform(as(get(TRAY).queryParam("page", "1").queryParam("size", "2"), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(2));
        mockMvc.perform(as(get(TRAY), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].appeal_id").value(APPEAL.toString()));
    }

    @Test
    @DisplayName("Resumen de entregas: una pagina invalida de la bandeja da 400")
    void anInvalidTrayPageIsABadRequest() throws Exception {
        when(appeals.pending(TestOrganizations.PRIMARY, TEACHER, null, null)).thenReturn(List.of());

        mockMvc.perform(as(get(TRAY).queryParam("size", "101"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
    }

    private static PendingAppealResponse pendingAppeal(final UUID appeal) {
        return new PendingAppealResponse(appeal, UUID.randomUUID(), UUID.randomUUID(), "Explique", "Maximo 5 lineas",
                "Una respuesta", new BigDecimal("60.00"), new BigDecimal("10.00"), 100, REASON, NOW, null);
    }

    @Test
    @DisplayName("HU122: content_id y challenge_id juntos en count devuelven 400")
    void countWithContentAndChallengeReturnsBadRequest() throws Exception {
        mockMvc.perform(as(get(TRAY + "/count").queryParam("content_id", UUID.randomUUID().toString())
                        .queryParam("challenge_id", UUID.randomUUID().toString()), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
        verify(appeals, never()).pendingCount(any(), anyString(), any(), any(), any());
    }

    @Test
    @DisplayName("HU122: challenge_id con formato invalido en la bandeja devuelve 400")
    void listWithInvalidChallengeIdReturnsBadRequest() throws Exception {
        mockMvc.perform(as(get(TRAY).queryParam("challenge_id", "invalido"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
        verify(appeals, never()).pending(any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("HU122: challenge_id con formato invalido en count devuelve 400")
    void countWithInvalidChallengeIdReturnsBadRequest() throws Exception {
        mockMvc.perform(as(get(TRAY + "/count").queryParam("challenge_id", "invalido"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU122: content_id con formato invalido en count devuelve 400")
    void countWithInvalidContentIdReturnsBadRequest() throws Exception {
        mockMvc.perform(as(get(TRAY + "/count").queryParam("content_id", "invalido"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU122: un alumno, un microservicio o una llamada sin identidad no pueden consultar el contador")
    void unauthorizedCallersCannotReadCount() throws Exception {
        mockMvc.perform(as(get(TRAY + "/count"), STUDENT, "STUDENT"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(TRAY + "/count")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "microservice-1"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(TRAY + "/count"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("HU122-CA7: el profesor modifica la nota con decision, points y teacher_response")
    void aTeacherResolves() throws Exception {
        final ResolveAppealRequest request = new ResolveAppealRequest(AppealDecision.MODIFIED, new BigDecimal("20.00"),
                "Tenias razon");
        when(appeals.resolve(TestOrganizations.PRIMARY, TEACHER, APPEAL, request)).thenReturn(new ResolvedAppealResponse(APPEAL,
                AppealStatus.MODIFIED, new BigDecimal("10.00"), new BigDecimal("20.00"), NOW));

        mockMvc.perform(as(post(RESOLVE), TEACHER, "PROFESSOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"MODIFIED\",\"points\":20.00,\"teacher_response\":\"Tenias razon\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MODIFIED"))
                .andExpect(jsonPath("$.new_points").value(20.00));
    }

    @Test
    @DisplayName("HU122-CA6: sin respuesta del profesor da 400 con teacher_response y no se resuelve")
    void aResolutionWithoutResponseIsRejected() throws Exception {
        mockMvc.perform(as(post(RESOLVE), TEACHER, "PROFESSOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"UPHELD\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("teacher_response"));

        verify(appeals, never()).resolve(any(), anyString(), any(), any());
    }
}
