package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the course sales summary through the real Spring Security filter chain and the
 * real service, so the role gate and the assignment check are exercised together.
 */
@SpringBootTest
@DisplayName("Resumen de ventas: roles y asignación con la cadena de seguridad real")
class CourseSalesSummarySecurityIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    private static final String URL = "/api/market/courses/COURSE_SALES_SEC_A/sales/summary";

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("ADMIN recibe 200 con el resumen en cero de un curso sin compras")
    void adminShouldGetAnEmptySummary() throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("usr-admin-001"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("COURSE_SALES_SEC_A"))
                .andExpect(jsonPath("$.confirmed_orders").value(0))
                .andExpect(jsonPath("$.failed_orders").value(0))
                .andExpect(jsonPath("$.offers.length()").value(0));
    }

    @Test
    @DisplayName("El docente que dicta el curso recibe 200")
    void professorOfTheCourseShouldBeAllowed() throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("201"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("El docente que no dicta el curso recibe 403 sin datos")
    void professorOfAnotherCourseShouldBeForbidden() throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.confirmed_orders").doesNotExist());
    }

    @Test
    @DisplayName("PROFESSOR, NOT_ADMIN no saltea el chequeo de asignación: 403 sin datos")
    void roleNameContainingAdminShouldNotSkipTheAssignmentCheck() throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR,NOT_ADMIN"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.confirmed_orders").doesNotExist());
    }

    @Test
    @DisplayName("PROFESSOR, ADMINISTRATIVE no saltea el chequeo de asignación: 403 sin datos")
    void roleNameStartingWithAdminShouldNotSkipTheAssignmentCheck() throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR,ADMINISTRATIVE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.confirmed_orders").doesNotExist());
    }

    @Test
    @DisplayName("STUDENT recibe 403")
    void studentShouldBeForbidden() throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("usr-student-001"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Sin identidad del Gateway recibe 401")
    void anonymousShouldBeUnauthorized() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }
}
