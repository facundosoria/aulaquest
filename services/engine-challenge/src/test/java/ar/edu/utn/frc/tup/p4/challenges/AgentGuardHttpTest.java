package ar.edu.utn.frc.tup.p4.challenges;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeController;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.AgentRequestGuardFilter;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Runs the agent guard inside the real filter chain, with person permissions enabled. */
@SpringBootTest(classes = AgentGuardHttpTest.WebSlice.class)
@AutoConfigureMockMvc
@TestPropertySource(properties = {"authz.mode=on",
        "spring.datasource.url=jdbc:h2:mem:agent-guard;DB_CLOSE_ON_EXIT=FALSE"})
@DirtiesContext
class AgentGuardHttpTest {

    private static final UUID CALLER = UUID.randomUUID();
    private static final String CHALLENGES = "/api/engine-challenge/challenges";
    private static final String UNSAFE_BODY = """
            {"title":"T","type":"PRACTICAL","difficulty":"BASIC","retries":1,"approval_threshold":60}""";

    @Autowired MockMvc http;
    @MockitoBean ChallengeLifecycle lifecycle;
    @MockitoBean ChallengeEditing editing;
    @MockitoBean ChallengeAttemptQueries attemptQueries;
    @MockitoBean ChallengeReads reads;
    @MockitoBean ChallengePreview preview;
    @MockitoBean ChallengeAuthoringParameters authoringValues;
    @MockitoBean PermissionSource permissions;

    private MockHttpServletRequestBuilder person(MockHttpServletRequestBuilder request, boolean agent) {
        MockHttpServletRequestBuilder built = request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, CALLER.toString()).header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .contentType(MediaType.APPLICATION_JSON);
        return agent ? built.header(IdentityHeaders.AGENT_CLIENT_ID, "claude-code") : built;
    }

    private void allowPermissions() {
        when(permissions.load(any())).thenReturn(new PermissionSnapshot(CALLER,
                TestOrganizations.TEST_ORGANIZATION, 1, Set.of("engine-challenge.challenge.write")));
    }

    @Test
    void anAgentCannotPublishEvenWithThePermission() throws Exception {
        allowPermissions();

        http.perform(person(patch(CHALLENGES + "/" + UUID.randomUUID() + "/estado"), true)
                        .content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        verify(lifecycle, never()).status(any(), any(), any(), any());
    }

    @Test
    void anAgentCreationWithoutAutoPublishFalseNeverReachesTheService() throws Exception {
        allowPermissions();

        http.perform(person(post(CHALLENGES), true).header("Idempotency-Key", "key-12345678")
                        .content(UNSAFE_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("agent.auto_publish_must_be_false"));

        verify(lifecycle, never()).create(any(), any(), any());
    }

    @Test
    void aHumanRequestIsNotAffectedByTheGuard() throws Exception {
        allowPermissions();

        http.perform(person(post(CHALLENGES), false).content(UNSAFE_BODY))
                .andExpect(status().is2xxSuccessful());

        verify(lifecycle).create(any(), any(), any());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({ChallengeController.class, SecurityConfig.class, GatewayIdentityFilter.class,
            CorrectionSignatureFilter.class, AgentRequestGuardFilter.class, ProblemDetailsFactory.class,
            GlobalExceptionHandler.class, EngineAuthzProblemFactory.class})
    static class WebSlice { }
}
