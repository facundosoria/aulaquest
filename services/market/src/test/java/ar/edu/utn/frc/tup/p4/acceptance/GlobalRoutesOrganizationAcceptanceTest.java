package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.support.IsolationHttp;
import ar.edu.utn.frc.tup.p4.support.OrganizationPermissionTestConfig;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The routes that read nothing of Mercado's own data by organization (the shared base templates)
 * still require the caller organization: a person without it gets
 * the 404 of an unknown route, and a person of any organization gets the same shared answer.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(OrganizationPermissionTestConfig.class)
@DisplayName("Global routes: the caller organization is still required")
class GlobalRoutesOrganizationAcceptanceTest {

    private static final String ERRORS = "https://tpi.utn.frc/errors/";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("the shared templates are served to a person of any organization and to nobody without one")
    void templatesRequireAnOrganizationButAreShared() throws Exception {
        String ofA = mvc.perform(IsolationHttp.as(get("/api/market/templates"), TestOrganizations.ORG_A, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String ofB = mvc.perform(IsolationHttp.as(get("/api/market/templates"), TestOrganizations.ORG_B, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(ofA).isEqualTo(ofB);
        mvc.perform(IsolationHttp.as(get("/api/market/templates"), null, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));
    }
}
