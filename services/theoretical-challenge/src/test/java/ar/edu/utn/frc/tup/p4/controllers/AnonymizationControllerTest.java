package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunResponse;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.AcademicRecordAnonymizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU19 - El borde HTTP de la anonimizacion, con el servicio de mentira: quien puede llamar, de donde
 * sale el ADMIN que ejecuta, la forma del cuerpo en snake_case y las validaciones del lote.
 *
 * <p>La regla de autorizacion se prueba en los dos sentidos (AGENTS.md §8): el ADMIN pasa y cualquier
 * otro rol, un microservicio o un pedido sin identidad no llegan al servicio.</p>
 */
@SpringBootTest
class AnonymizationControllerTest {

    private static final String PATH = "/api/theoretical-challenge/admin/anonymizations";
    private static final String ADMIN = "c52e3859-effd-540d-86ad-7639952a52cd";
    private static final String BODY = "{\"student_ids\":[\"alumna-ana\",\"alumno-bruno\"]}";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private AcademicRecordAnonymizer anonymizer;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    // ---------- Seguridad ----------

    @Test
    @DisplayName("HU19 - el ADMIN anonimiza el lote, y quien ejecuta es el id que trae el gateway")
    void theAdminRunsTheBatchAsTheGatewayIdentity() throws Exception {
        when(anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana", "alumno-bruno"))).thenReturn(summary(2, 2, 5));

        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed_by").value(ADMIN))
                .andExpect(jsonPath("$.requested_students").value(2))
                .andExpect(jsonPath("$.anonymized_students").value(2))
                .andExpect(jsonPath("$.anonymized_attempts").value(5))
                .andExpect(jsonPath("$.retention_years").value(5))
                .andExpect(jsonPath("$.run_id").exists())
                .andExpect(jsonPath("$.executed_at").exists());
    }

    @Test
    @DisplayName("HU19 / D12 - el resumen no trae ningun identificador de alumno")
    void theSummaryCarriesNoStudentIds() throws Exception {
        when(anonymizer.anonymize(eq(TestOrganizations.PRIMARY), eq(ADMIN), anyList())).thenReturn(summary(2, 2, 5));

        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_ids").doesNotExist())
                .andExpect(jsonPath("$.student_id").doesNotExist())
                .andExpect(jsonPath("$.codes").doesNotExist())
                .andExpect(content -> assertThat(content.getResponse()
                        .getContentAsString()).doesNotContain("alumna-ana").doesNotContain("alumno-bruno"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR"})
    @DisplayName("HU19 - cualquier rol de persona que no sea ADMIN recibe 403 y el servicio no se llama")
    void anyOtherRoleGets403(final String role) throws Exception {
        mockMvc.perform(post(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "e590123b-32b4-5750-846d-b85da2473b4a")
                        .header(IdentityHeaders.USER_ROLES, role)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());

        verify(anonymizer, never()).anonymize(eq(TestOrganizations.PRIMARY), anyString(), anyList());
    }

    @Test
    @DisplayName("HU19 - otro microservicio recibe 403 aunque traiga el rol ADMIN: el proceso lo ejecuta una persona")
    void aMicroserviceGets403EvenWithTheAdminRole() throws Exception {
        mockMvc.perform(post(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());

        verify(anonymizer, never()).anonymize(eq(TestOrganizations.PRIMARY), anyString(), anyList());
    }

    @Test
    @DisplayName("HU19 - sin los headers de identidad responde 401 y el servicio no se llama")
    void withoutIdentityGets401() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());

        verify(anonymizer, never()).anonymize(eq(TestOrganizations.PRIMARY), anyString(), anyList());
    }

    @Test
    @DisplayName("HU19 - un ADMIN que tambien es profesor puede ejecutar: alcanza con tener el rol ADMIN")
    void aUserWithAdminAmongOtherRolesCanRun() throws Exception {
        when(anonymizer.anonymize(eq(TestOrganizations.PRIMARY), eq(ADMIN), anyList())).thenReturn(summary(2, 0, 0));

        mockMvc.perform(post(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, ADMIN)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR,ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    // ---------- Validacion del cuerpo ----------

    @Test
    @DisplayName("HU19 - un lote vacio da 400 con el campo como viaja")
    void anEmptyBatchGets400() throws Exception {
        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON).content("{\"student_ids\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("student_ids")));

        verify(anonymizer, never()).anonymize(eq(TestOrganizations.PRIMARY), anyString(), anyList());
    }

    @Test
    @DisplayName("HU19 - un cuerpo sin student_ids da 400")
    void aMissingBatchGets400() throws Exception {
        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verify(anonymizer, never()).anonymize(eq(TestOrganizations.PRIMARY), anyString(), anyList());
    }

    @Test
    @DisplayName("HU19 - un id vacio dentro del lote da 400")
    void aBlankIdGets400() throws Exception {
        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_ids\":[\"alumna-ana\",\"  \"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("identificadores vacios")));
    }

    @Test
    @DisplayName("HU19 - un id mas largo que la columna da 400, y el mensaje no lo repite")
    void aTooLongIdGets400WithoutEchoingIt() throws Exception {
        final String tooLong = "x".repeat(256);

        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_ids\":[\"" + tooLong + "\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("255 caracteres")))
                .andExpect(content -> assertThat(content.getResponse()
                        .getContentAsString()).doesNotContain(tooLong));
    }

    @Test
    @DisplayName("HU19 - el nombre en camelCase no es el del contrato: studentIds no se acepta (AGENTS.md §6.6)")
    void theCamelCaseKeyIsNotTheContract() throws Exception {
        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentIds\":[\"alumna-ana\"]}"))
                .andExpect(status().isBadRequest());

        verify(anonymizer, never()).anonymize(eq(TestOrganizations.PRIMARY), anyString(), anyList());
    }

    @Test
    @DisplayName("HU19 / D13 - el 409 del servicio llega como ErrorApi, con el mensaje tal cual")
    void theConflictArrivesAsErrorApi() throws Exception {
        when(anonymizer.anonymize(eq(TestOrganizations.PRIMARY), eq(ADMIN), anyList())).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT,
                "student_ids: anonymization.retention_not_met; blocked: 1; open_attempts: 1; recent_activity: 0"));

        mockMvc.perform(asAdmin(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(containsString("anonymization.retention_not_met")));
    }

    // ---------- Historial ----------

    @Test
    @DisplayName("HU19 (extra) - el ADMIN lee el historial con la pagina pedida")
    void theAdminReadsTheHistory() throws Exception {
        when(anonymizer.history(TestOrganizations.PRIMARY, 1, 5)).thenReturn(new AnonymizationRunPageResponse(
                List.of(summary(3, 2, 4)), 1, 5, 6, 2));

        mockMvc.perform(asAdmin(get(PATH)).param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].anonymized_attempts").value(4))
                .andExpect(jsonPath("$.total_elements").value(6))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5));
    }

    @Test
    @DisplayName("HU19 (extra) - sin parametros, el historial pide la primera pagina de 20")
    void theHistoryDefaultsToTheFirstPageOfTwenty() throws Exception {
        when(anonymizer.history(TestOrganizations.PRIMARY, 0, 20)).thenReturn(new AnonymizationRunPageResponse(List.of(), 0, 20, 0, 0));

        mockMvc.perform(asAdmin(get(PATH))).andExpect(status().isOk());

        verify(anonymizer).history(TestOrganizations.PRIMARY, 0, 20);
    }

    @Test
    @DisplayName("HU19 (extra) - un profesor no puede leer el historial")
    void aProfessorCannotReadTheHistory() throws Exception {
        mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "5f840e33-06e3-50a4-957f-3d35f1571d37")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isForbidden());

        verify(anonymizer, never()).history(eq(TestOrganizations.PRIMARY), anyInt(), anyInt());
    }

    @Test
    @DisplayName("HU19 (extra) - el historial sin identidad da 401")
    void theHistoryWithoutIdentityGets401() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());

        verify(anonymizer, never()).history(eq(TestOrganizations.PRIMARY), anyInt(), anyInt());
    }

    // ---------- helpers ----------

    private static MockHttpServletRequestBuilder asAdmin(final MockHttpServletRequestBuilder builder) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, ADMIN)
                .header(IdentityHeaders.USER_ROLES, "ADMIN");
    }

    private static AnonymizationRunResponse summary(final int requested, final int students, final int attempts) {
        return new AnonymizationRunResponse(UUID.randomUUID(), ADMIN, Instant.parse("2031-03-01T03:00:00Z"), 5,
                requested, students, attempts);
    }
}

