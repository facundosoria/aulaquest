package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assistant.web.AssistantCompletionsController;
import ar.edu.utn.frc.tup.p4.assistant.web.AssistantExceptionHandler;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The budget headers of a step, the 403 of an exhausted budget and the unchanged answer without budget. */
class AssistantCompletionsBudgetTest {

    private static final String PATH = "/api/practical-challenge/assessment/sessions/" + AssistantKit.SESSION
            + "/ai/completions";

    private static MockMvc mvc(AssistantKit kit) {
        return MockMvcBuilders.standaloneSetup(new AssistantCompletionsController(kit.service, kit.properties))
                .setControllerAdvice(new AssistantExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge").build();
    }

    private static MockHttpServletRequestBuilder request(AssistantKit kit, String body) {
        return post(PATH).requestAttr(SessionPrincipal.ATTRIBUTE, kit.principal)
                .contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-AI-Turn-Id", UUID.randomUUID().toString())
                .header("Idempotency-Key", UUID.randomUUID().toString());
    }

    private static MockHttpServletResponse send(AssistantKit kit, String body) throws Exception {
        return mvc(kit).perform(request(kit, body)).andReturn().getResponse();
    }

    @Test
    void anAttemptWithoutBudgetAnswersWithoutAnyBudgetHeader() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");

        MockHttpServletResponse response = send(kit, AssistantKit.body("hi"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderNames()).noneMatch(name -> name.startsWith("X-AI-Budget"));
    }

    @Test
    void aStepCarriesTheUsedValuesIncludingItselfAndTheTurnLimit() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        kit.useAttempt(5);

        send(kit, AssistantKit.body("one"));
        MockHttpServletResponse second = send(kit, AssistantKit.body("two"));

        assertThat(second.getStatus()).isEqualTo(200);
        assertThat(second.getHeader("X-AI-Budget-Turns-Used")).isEqualTo("2");
        assertThat(second.getHeader("X-AI-Budget-Turns-Max")).isEqualTo("5");
        assertThat(second.getHeader("X-AI-Budget-Steps-Used")).isEqualTo("2");
        assertThat(second.getHeader("X-AI-Budget-Steps-Max")).isNull();
    }

    @Test
    void anAttemptWithoutATurnLimitSendsNoBudgetHeaderAndNeverStopsOnSteps() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        kit.useAttempt(null);

        MockHttpServletResponse response = send(kit, AssistantKit.body("one"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderNames()).noneMatch(name -> name.startsWith("X-AI-Budget"));
    }

    @Test
    void anExhaustedBudgetIsA403PolicyDenialWithTheReasonAndNoBudgetHeaders() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        kit.useAttempt(1);
        send(kit, AssistantKit.body("one"));

        MockHttpServletResponse rejected = send(kit, AssistantKit.body("two"));

        assertThat(rejected.getStatus()).isEqualTo(403);
        JsonNode problem = AssistantKit.JSON.readTree(rejected.getContentAsString());
        assertThat(problem.get("code").asString()).isEqualTo("ai-policy-denied");
        assertThat(problem.get("params").get("reason").asString()).isEqualTo("TURN_BUDGET");
        assertThat(kit.llm.calls).isEqualTo(1);
    }
}
