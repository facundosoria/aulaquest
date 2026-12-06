package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.models.ItemBankQuery;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU112 - In {@code shadow} the legacy role still decides and every disagreement with the permission computed by
 * Users is logged as {@code authz.shadow.diff}: turning the starter on changes nothing for any role until the mode
 * is {@code on}.
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=shadow")
@ExtendWith(OutputCaptureExtension.class)
class AuthorizationShadowModeTest {

    private static final String ITEMS = "/api/theoretical-challenge/items";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private TestPermissions users;

    @MockitoBean
    private ItemService itemService;

    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(itemService.listItems(any(), anyString(), any(ItemBankQuery.class)))
                .thenReturn(new PageResponseDto<>(List.of(), 0, 10, 0, 0));
    }

    @Test
    @DisplayName("HU112 shadow: un PROFESSOR al que Users le niega item.read sigue entrando (decide el rol) y queda el diff")
    void theRoleStillAllowsAndTheDifferenceIsLogged(final CapturedOutput output) throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);
        users.deny(professor, Permissions.ITEM_READ);

        mvc.perform(as(get(ITEMS), professor, Permissions.PROFESSOR)).andExpect(status().isOk());

        assertThat(output).contains("authz.shadow.diff");
    }

    @Test
    @DisplayName("HU112 shadow: un STUDENT con ALLOW de item.read sigue sin entrar (decide el rol)")
    void theRoleStillDenies() throws Exception {
        final UUID student = UUID.randomUUID();
        users.account(student, TestOrganizations.PRIMARY, Permissions.STUDENT);
        users.allow(student, Permissions.ITEM_READ);

        mvc.perform(as(get(ITEMS), student, Permissions.STUDENT)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU112 shadow: cuando rol y permiso coinciden no hay diff")
    void agreementLogsNoDifference(final CapturedOutput output) throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);

        mvc.perform(as(get(ITEMS), professor, Permissions.PROFESSOR)).andExpect(status().isOk());

        assertThat(output).doesNotContain("authz.shadow.diff");
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final UUID user,
                                                    final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, role);
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
