package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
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
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for Spring Security configuration behind API Gateway.
 */
@SpringBootTest
class SecurityConfigTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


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
    @DisplayName("Endpoint público /api/market/public/ping debe permitir acceso anónimo (200 OK)")
    void publicPingShouldBeAccessibleWithoutAuth() throws Exception {
        mockMvc.perform(get("/api/market/public/ping"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Endpoint protegido debe rechazar peticiones sin credenciales (401 Not Authenticated)")
    void protectedEndpointShouldRejectAnonymousRequest() throws Exception {
        mockMvc.perform(get("/api/market/courses/COURSE_PROG4_2026/catalog"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("401 del filtro de seguridad usa el contrato común: code UNAUTHENTICATED, timestamp con zona")
    void unauthenticatedBodyUsesCommonContract() throws Exception {
        mockMvc.perform(get("/api/market/courses/COURSE_PROG4_2026/catalog").header("X-Request-Id", "req-401"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"))
                .andExpect(jsonPath("$.title").value("Not authenticated"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.params").isMap())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.request_id").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")))
                .andExpect(jsonPath("$.instance").value("/api/market/courses/COURSE_PROG4_2026/catalog"));
    }

    @Test
    @DisplayName("Endpoint protegido debe permitir acceso con headers de Gateway válidos")
    void protectedEndpointShouldAllowRequestWithValidGatewayHeaders() throws Exception {
        mockMvc.perform(get("/api/market/courses/COURSE_PROG4_2026/catalog")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("usr-student-001"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk());
    }
}
