package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.services.QuizDraftService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The agent guard with the real servlet filter chain. {@code @AutoConfigureMockMvc} registers every filter bean the
 * way the embedded server does, so this proves the guard is actually in the chain, which the unit tests that build
 * the filter by hand cannot.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AgentRequestGuardRegistrationTest {

    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final UUID COURSE = UUID.fromString("3c9d2f1e-6a4b-4c8d-9e0f-1a2b3c4d5e6f");

    /** Deleting a quiz draft is outside the agent surface. */
    private static final String DENIED_ROUTE = "/api/theoretical-challenge/courses/" + COURSE + "/quiz-draft";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private QuizDraftService drafts;

    private static MockHttpServletRequestBuilder asProfessor(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    @Test
    @DisplayName("An agent request to a route outside the agent surface gets 403 from the registered guard")
    void anAgentOnADeniedRouteIsForbidden() throws Exception {
        mvc.perform(asProfessor(delete(DENIED_ROUTE)).header(IdentityHeaders.AGENT_CLIENT_ID, "claude-code"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(jsonPath("$.message").value("Esta operacion no esta disponible para un agente"));

        verifyNoInteractions(drafts);
    }

    @Test
    @DisplayName("The same request without the agent header is a human one and reaches the controller")
    void theSameHumanRequestIsUntouched() throws Exception {
        mvc.perform(asProfessor(delete(DENIED_ROUTE))).andExpect(status().isNoContent());

        verify(drafts).delete(TestOrganizations.PRIMARY, TEACHER, COURSE);
    }
}
