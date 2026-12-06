package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #204 CA6-7: el permiso global y la pertenencia al curso son requisitos independientes en modo on. */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
@Transactional
class CourseBankPermissionTest {

    private static final UUID COURSE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000204");
    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String COHORT = "cohortId";
    private static final String BODY = "{\"statement\":\"Pregunta autorizada\",\"type\":\"TRUE_FALSE\",\"payload\":{},"
            + "\"criterion\":{\"correct_value\":true}}";

    @Autowired private WebApplicationContext context;
    @Autowired private TestPermissions users;
    @MockitoBean private G02Port courses;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"GESTOR", "PROFESSOR"})
    @DisplayName("#204: con permisos y asignacion se permite leer y crear en modo on")
    void permissionAndMembershipAllowAccess(final String role) throws Exception {
        final UUID user = account(role);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, user)).thenReturn(
                Optional.of(new CohortMembership(COURSE, CohortRole.valueOf(role), true, true)));

        mvc.perform(as(get(ITEMS).param(COHORT, COURSE.toString()), user, role)).andExpect(status().isOk());
        mvc.perform(as(post(ITEMS).param(COHORT, COURSE.toString()), user, role)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isCreated());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"GESTOR", "PROFESSOR", "ADMIN", "STUDENT"})
    @DisplayName("#204: conceder permisos no habilita un banco ajeno ni permite crear en el")
    void permissionDoesNotReplaceMembership(final String role) throws Exception {
        final UUID user = account(role);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, user)).thenReturn(Optional.empty());

        mvc.perform(as(get(ITEMS).param(COHORT, COURSE.toString()), user, role))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value(CourseBankGuard.REJECTION));
        mvc.perform(as(post(ITEMS).param(COHORT, COURSE.toString()), user, role)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("#204: la asignacion de gestor no reemplaza los permisos; un DENY prevalece")
    void membershipDoesNotReplacePermissions() throws Exception {
        final UUID user = account(Permissions.GESTOR);
        users.deny(user, Permissions.ITEM_READ);
        users.deny(user, Permissions.ITEM_WRITE);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, user)).thenReturn(
                Optional.of(new CohortMembership(COURSE, CohortRole.GESTOR, true, true)));

        mvc.perform(as(get(ITEMS).param(COHORT, COURSE.toString()), user, Permissions.GESTOR))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.params.reason").value("permission"));
        mvc.perform(as(post(ITEMS).param(COHORT, COURSE.toString()), user, Permissions.GESTOR)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
    }

    private UUID account(final String role) {
        final UUID user = UUID.randomUUID();
        users.account(user, TestOrganizations.PRIMARY, role);
        // El catalogo central debe otorgarlos al gestor: no se simula que su paquete ya los incluye.
        users.allow(user, Permissions.ITEM_READ);
        users.allow(user, Permissions.ITEM_WRITE);
        return user;
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder builder,
                                                     final UUID user, final String role) {
        return builder.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user.toString()).header(IdentityHeaders.USER_ROLES, role);
    }

    @TestConfiguration
    static class Users {
        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }

}
