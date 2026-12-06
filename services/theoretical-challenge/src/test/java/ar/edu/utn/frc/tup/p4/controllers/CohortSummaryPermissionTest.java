package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #169 en modo {@code on}: el resumen lo abre {@code theoretical-challenge.correction.read}, el codigo acordado
 * con Backoffice. En el catalogo real ({@code tpi-system-compose}, {@code registry/services.yml}, desde
 * {@code tpi-system-compose#317}) ese codigo esta en los paquetes de ADMIN, GESTOR y PROFESSOR; los paquetes de
 * {@code TestPermissions} todavia no se lo dan a ADMIN ni a GESTOR, asi que aca se les otorga explicito, como lo
 * haria el catalogo.
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
@Transactional
class CohortSummaryPermissionTest {

    private static final String SUMMARY = "/api/theoretical-challenge/courses/7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e10/summary";
    private static final UUID COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e10");
    private static final String PERMISSION_DENIAL = "\"reason\":\"permission\"";

    @Autowired private WebApplicationContext context;
    @Autowired private TestPermissions users;
    @MockitoBean private G02Port courses;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(courses.lookup(eq(TestOrganizations.PRIMARY), eq(COHORT), any())).thenReturn(CohortLookup.outsider());
    }

    @Test
    @DisplayName("#169: el paquete de PROFESOR trae correction.read: un docente de la cohorte lee el resumen")
    void theProfessorPackReadsTheSummary() throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);
        when(courses.lookup(TestOrganizations.PRIMARY, COHORT, professor)).thenReturn(
                CohortLookup.member(new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)));

        summary(professor, Permissions.PROFESSOR).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    @DisplayName("#169: el ADMIN y el GESTOR con correction.read, como en el catalogo real, leen sin asignacion")
    void anAdminOrManagerWithThePermissionReadsTheSummary(final String role) throws Exception {
        final UUID caller = UUID.randomUUID();
        users.account(caller, TestOrganizations.PRIMARY, role);
        users.allow(caller, Permissions.CORRECTION_READ);

        summary(caller, role).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"STUDENT", "ADMIN", "GESTOR"})
    @DisplayName("#169: sin correction.read el resumen da 403 por permiso, sin llegar a Cursos")
    void withoutThePermissionItIsForbidden(final String role) throws Exception {
        final UUID caller = UUID.randomUUID();
        users.account(caller, TestOrganizations.PRIMARY, role);

        summary(caller, role).andExpect(status().isForbidden())
                .andExpect(content().string(containsString(PERMISSION_DENIAL)));
    }

    private ResultActions summary(final UUID user, final String role) throws Exception {
        return mvc.perform(get(SUMMARY)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, role));
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
