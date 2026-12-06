package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactHistoryItem;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactResponse;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.IntegrityContactService;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
 * HU117 - El borde HTTP del contacto: solo profesor o administrador, con el id que trae el gateway, 201 con el
 * acuse en snake_case, y los errores de validacion, de autorizacion y de estado.
 */
@SpringBootTest
class IntegrityContactControllerTest {

    // The gateway sends UUID identities scoped to an organization.
    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final String ADMIN = "a1d0c1a5-0000-4000-8000-0000000000ad";
    private static final String FOREIGN_TEACHER = "f0e1d2c3-0000-4000-8000-00000000f0e1";
    private static final UUID EVALUATION = UUID.fromString("5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58");
    private static final UUID FLAG = UUID.fromString("9a0b1c2d-3e4f-4a5b-8c6d-7e8f9a0b1c2d");
    private static final String PATH = "/api/theoretical-challenge/corrections/integrity/" + EVALUATION
            + "/flags/" + FLAG + "/contact";
    private static final String HISTORY_PATH = "/api/theoretical-challenge/corrections/integrity/" + EVALUATION
            + "/flags/" + FLAG + "/contacts";
    private static final String BODY = "{\"message\":\"Pasa por mi consulta el jueves.\"}";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private IntegrityContactService contacts;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("HU117 CA1 - el profesor autor recibe 201 con el contacto, la alerta CONTACTED y notified en snake_case")
    void teacherGetsCreatedWithSnakeCaseBody() throws Exception {
        final UUID contact = UUID.randomUUID();
        when(contacts.contact(eq(TestOrganizations.PRIMARY), eq(TEACHER), eq(EVALUATION), eq(FLAG), anyString()))
                .thenReturn(new IntegrityContactResponse(contact, IntegrityFlagStatus.CONTACTED, false));

        mockMvc.perform(post(PATH).contentType("application/json").content(BODY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contact_id").value(contact.toString()))
                .andExpect(jsonPath("$.flag_status").value("CONTACTED"))
                .andExpect(jsonPath("$.notified").value(false))
                .andExpect(jsonPath("$.contactId").doesNotExist());
    }

    @Test
    @DisplayName("HU117 CA1 - el profesor no manda el alumno: el servicio recibe solo el mensaje del pedido")
    void serviceReceivesOnlyTheMessageFromTheBody() throws Exception {
        when(contacts.contact(any(UUID.class), anyString(), any(), any(), anyString()))
                .thenReturn(new IntegrityContactResponse(UUID.randomUUID(), IntegrityFlagStatus.CONTACTED, true));

        mockMvc.perform(post(PATH).contentType("application/json")
                        .content("{\"message\":\"Hola\",\"student_id\":\"otro-alumno\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.notified").value(true));
        verify(contacts).contact(eq(TestOrganizations.PRIMARY), eq(TEACHER), eq(EVALUATION), eq(FLAG), eq("Hola"));
    }

    @Test
    @DisplayName("A7 / HU117 CA4 - la migracion por curso saca al ADMIN; contacta el profesor del curso")
    void adminCannotContact() throws Exception {
        mockMvc.perform(post(PATH).contentType("application/json").content(BODY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, ADMIN).header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU117 CA4 - sin texto no se contacta: 400 con message: integrity.message.required")
    void missingMessageIsBadRequest() throws Exception {
        mockMvc.perform(post(PATH).contentType("application/json").content("{}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("message: integrity.message.required")));
        verify(contacts, never()).contact(any(UUID.class), anyString(), any(), any(), anyString());
    }

    @Test
    @DisplayName("HU117 CA4 - un mensaje de mas de 500 caracteres da 400")
    void tooLongMessageIsBadRequest() throws Exception {
        final String longMessage = "x".repeat(501);
        mockMvc.perform(post(PATH).contentType("application/json").content("{\"message\":\"" + longMessage + "\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].params.rule").value("integrity.message.too_long"))
                .andExpect(jsonPath("$.errors[0].params.max").value(500))
                .andExpect(jsonPath("$.message", containsString("message: integrity.message.too_long")));
        verify(contacts, never()).contact(any(UUID.class), anyString(), any(), any(), anyString());
    }

    @Test
    @DisplayName("HU117 CA4 - un alumno no contacta: 403 y el servicio no se entera")
    void studentCannotContact() throws Exception {
        mockMvc.perform(post(PATH).contentType("application/json").content(BODY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        verify(contacts, never()).contact(any(UUID.class), anyString(), any(), any(), anyString());
    }

    @Test
    @DisplayName("HU117 CA4 - un profesor ajeno o una evaluacion inexistente da 404")
    void foreignTeacherGetsNotFound() throws Exception {
        when(contacts.contact(eq(TestOrganizations.PRIMARY), eq(FOREIGN_TEACHER), eq(EVALUATION), eq(FLAG), anyString()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));

        mockMvc.perform(post(PATH).contentType("application/json").content(BODY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, FOREIGN_TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU117 CA2 - una alerta descartada o confirmada da 409")
    void resolvedFlagIsConflict() throws Exception {
        when(contacts.contact(eq(TestOrganizations.PRIMARY), eq(TEACHER), eq(EVALUATION), eq(FLAG), anyString()))
                .thenThrow(new TheoryException(TheoryErrorCode.THEORY_INTEGRITY_FLAG_RESOLVED,
                        "la alerta ya fue descartada o confirmada"));

        mockMvc.perform(post(PATH).contentType("application/json").content(BODY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_INTEGRITY_FLAG_RESOLVED"));
    }

    @Test
    @DisplayName("HU117 CA2 - el profesor autor lee el historial en orden, en snake_case y sin cache compartida")
    void teacherReadsTheHistoryInOrder() throws Exception {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        when(contacts.history(eq(TestOrganizations.PRIMARY), eq(TEACHER), eq(false), eq(EVALUATION), eq(FLAG))).thenReturn(List.of(
                new IntegrityContactHistoryItem(first, TEACHER, "Primero", Instant.parse("2026-10-22T14:05:00Z")),
                new IntegrityContactHistoryItem(second, TEACHER, "Segundo", Instant.parse("2026-10-22T14:06:00Z"))));

        mockMvc.perform(get(HISTORY_PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$[0].contact_id").value(first.toString()))
                .andExpect(jsonPath("$[0].actor_id").value(TEACHER))
                .andExpect(jsonPath("$[0].message").value("Primero"))
                .andExpect(jsonPath("$[1].contact_id").value(second.toString()))
                .andExpect(jsonPath("$[1].message").value("Segundo"))
                .andExpect(jsonPath("$[0].contactId").doesNotExist());
    }

    @Test
    @DisplayName("HU117 CA4 - un alumno no lee el historial: 403 y el servicio no se entera")
    void studentCannotReadTheHistory() throws Exception {
        mockMvc.perform(get(HISTORY_PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        verify(contacts, never()).history(any(UUID.class), anyString(), anyBoolean(), any(), any());
    }

    @Test
    @DisplayName("HU117 CA4 - un profesor ajeno da 404 al leer el historial")
    void foreignTeacherGetsNotFoundForTheHistory() throws Exception {
        when(contacts.history(eq(TestOrganizations.PRIMARY), eq(FOREIGN_TEACHER), anyBoolean(), eq(EVALUATION), eq(FLAG)))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));

        mockMvc.perform(get(HISTORY_PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, FOREIGN_TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU117 CA4 - una alerta que no es de esa evaluacion da 404 al leer el historial")
    void flagOfAnotherEvaluationGetsNotFoundForTheHistory() throws Exception {
        when(contacts.history(eq(TestOrganizations.PRIMARY), eq(TEACHER), anyBoolean(), eq(EVALUATION), eq(FLAG)))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la alerta"));

        mockMvc.perform(get(HISTORY_PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }
}
