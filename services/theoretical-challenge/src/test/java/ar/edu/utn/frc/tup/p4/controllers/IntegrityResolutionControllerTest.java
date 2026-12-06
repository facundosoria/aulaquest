package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionResponse;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.IntegrityResolutionService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU116 - El borde HTTP de la resolucion de alertas: solo profesor o ADMIN, el wire en snake_case y el
 * profesor que trae el gateway.
 */
@SpringBootTest
class IntegrityResolutionControllerTest {

    private static final String PATH = "/api/theoretical-challenge/corrections/integrity/%s/flags/%s";
    // The gateway sends UUID identities scoped to an organization.
    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final String ADMIN = "a1d0c1a5-0000-4000-8000-0000000000ad";
    private static final UUID EVALUATION = UUID.fromString("5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58");
    private static final UUID FLAG = UUID.fromString("9e2d4f6a-1b3c-4d5e-8f7a-0b1c2d3e4f50");
    private static final String REASON = "El alumno pego el enunciado completo";
    private static final String BODY = "{\"action\":\"ANNUL_ITEM\",\"reason\":\"" + REASON + "\"}";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private IntegrityResolutionService resolutions;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("HU116 CA1: el profesor resuelve con el id que trae el gateway y recibe el wire en snake_case")
    void aTeacherResolvesWithTheGatewayIdentity() throws Exception {
        when(resolutions.resolve(eq(TestOrganizations.PRIMARY), eq(EVALUATION), eq(FLAG), anyString(), any(IntegrityResolutionRequest.class)))
                .thenReturn(new IntegrityResolutionResponse(FLAG, IntegrityFlagStatus.CONFIRMED,
                        new BigDecimal("80.00"), new BigDecimal("60.00"), List.of(FLAG)));

        this.mockMvc.perform(patch(String.format(PATH, EVALUATION, FLAG))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flag_id").value(FLAG.toString()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.grade_before").value(80.00))
                .andExpect(jsonPath("$.grade_after").value(60.00))
                .andExpect(jsonPath("$.resolved_flags[0]").value(FLAG.toString()));

        verify(resolutions).resolve(eq(TestOrganizations.PRIMARY), eq(EVALUATION), eq(FLAG), eq(TEACHER),
                eq(new IntegrityResolutionRequest(IntegrityResolutionAction.ANNUL_ITEM, REASON)));
    }

    @Test
    @DisplayName("HU54 T10 / HU116: el limite previo de 500 caracteres se valida antes de la transaccion")
    void oversizedIntegrityReasonNeverReachesTheTransactionalService() throws Exception {
        this.mockMvc.perform(patch(String.format(PATH, EVALUATION, FLAG)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ANNUL_ITEM\",\"reason\":\"" + "a".repeat(501) + "\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "42").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].params.rule").value("integrity.reason.too_long"))
                .andExpect(jsonPath("$.errors[0].params.max").value(500));

        verify(resolutions, never()).resolve(any(UUID.class), any(), any(), anyString(), any());
    }

    @Test
    @DisplayName("A7 / HU116 CA1: la migracion por curso saca al ADMIN; resolver queda para el profesor del curso")
    void anAdminCannotResolve() throws Exception {
        this.mockMvc.perform(patch(String.format(PATH, EVALUATION, FLAG))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"DISMISS\"}")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, ADMIN)
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isForbidden());

        verify(resolutions, never()).resolve(any(UUID.class), any(), any(), anyString(), any());
    }

    @Test
    @DisplayName("HU116 CA6: un alumno no resuelve alertas y da 403 sin llegar al servicio")
    void aStudentGetsForbiddenAndNothingChanges() throws Exception {
        this.mockMvc.perform(patch(String.format(PATH, EVALUATION, FLAG))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());

        verify(resolutions, never()).resolve(any(UUID.class), any(), any(), anyString(), any());
    }
}
