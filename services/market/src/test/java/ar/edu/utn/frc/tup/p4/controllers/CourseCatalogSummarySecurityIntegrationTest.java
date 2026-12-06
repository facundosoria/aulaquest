package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the catalog summary endpoint through the real Spring Security filter chain, so the
 * {@code @PreAuthorize} role gate is exercised (standalone MockMvc tests skip it).
 */
@SpringBootTest
@DisplayName("Resumen de vitrinas: control de roles con la cadena de seguridad real")
class CourseCatalogSummarySecurityIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    private static final String URL = "/api/market/courses/catalog/summary";

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("ADMIN recibe 200 con una entrada por cohorte pedida")
    void adminShouldBeAllowed() throws Exception {
        mockMvc.perform(get(URL)
                        .param("courseIds", "COURSE_SUMMARY_SEC_A,COURSE_SUMMARY_SEC_B")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("usr-admin-001"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].course_id").value("COURSE_SUMMARY_SEC_A"))
                .andExpect(jsonPath("$[0].active_offers").value(0));
    }

    @Test
    @DisplayName("US-5214 T05: un servicio con MS recibe 200 con una entrada por cohorte pedida")
    void msServiceShouldBeAllowed() throws Exception {
        mockMvc.perform(get(URL)
                        .param("courseIds", "COURSE_SUMMARY_SEC_A,COURSE_SUMMARY_SEC_B")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "svc-summary")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS," + MarketServiceScopes.CATALOG_READ)
                        .header(IdentityHeaders.USER_ID, TestUsers.id("svc-caller"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    @DisplayName("STUDENT recibe 403")
    void studentShouldBeForbidden() throws Exception {
        mockMvc.perform(get(URL)
                        .param("courseIds", "COURSE_SUMMARY_SEC_A")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("usr-student-001"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Sin identidad del Gateway recibe 401")
    void anonymousShouldBeUnauthorized() throws Exception {
        mockMvc.perform(get(URL).param("courseIds", "COURSE_SUMMARY_SEC_A"))
                .andExpect(status().isUnauthorized());
    }
}
