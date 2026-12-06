package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantLlmClient;
import ar.edu.utn.frc.tup.p4.assistant.web.AssistantCompletionsController;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.web.AssistantExceptionHandler;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AssistantCompletionsControllerTest {

    private static final String PATH = "/api/practical-challenge/assessment/sessions/" + AssistantKit.SESSION
            + "/ai/completions";

    private MockMvc mvc(AssistantKit kit) {
        return MockMvcBuilders.standaloneSetup(new AssistantCompletionsController(kit.service, kit.properties))
                .setControllerAdvice(new AssistantExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/practical-challenge").build();
    }

    private MockHttpServletRequestBuilder request(AssistantKit kit, String path, String body, UUID key) {
        return request(kit, path, body, key, UUID.randomUUID().toString());
    }

    private MockHttpServletRequestBuilder request(AssistantKit kit, String path, String body, UUID key,
            String turn) {
        MockHttpServletRequestBuilder builder = post(path).requestAttr(SessionPrincipal.ATTRIBUTE, kit.principal)
                .contentType(MediaType.APPLICATION_JSON).content(body).header("X-Assessment-Contract", "1.1")
                .header("X-Request-Id", UUID.randomUUID().toString())
                .header("X-AI-Turn-Id", turn);
        return key == null ? builder : builder.header("Idempotency-Key", key.toString());
    }

    @Test
    void assistedReturns200WithTheOpenAiJsonAndSnakeCaseKeys() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");

        MvcResult result = mvc(kit).perform(request(kit, PATH, AssistantKit.body("How do I sum?"), UUID.randomUUID()))
                .andExpect(status().isOk()).andReturn();

        JsonNode answer = AssistantKit.JSON.readTree(result.getResponse().getContentAsString());
        assertThat(result.getResponse().getContentType()).startsWith("application/json");
        assertThat(answer.propertyNames()).containsExactlyInAnyOrder("id", "object", "created", "model", "choices",
                "usage");
        assertThat(answer.get("usage").propertyNames()).containsExactlyInAnyOrder("prompt_tokens",
                "completion_tokens", "total_tokens");
        assertThat(answer.get("choices").get(0).propertyNames()).containsExactlyInAnyOrder("index", "message",
                "finish_reason");
    }

    @Test
    void nonePolicyAnswers403ProblemDetailsWithTheCodeAndNeverCallsTheLlm() throws Exception {
        AssistantKit kit = AssistantKit.of("NONE");

        MvcResult result = mvc(kit).perform(request(kit, PATH, AssistantKit.body("hi"), UUID.randomUUID()))
                .andExpect(status().isForbidden()).andReturn();

        JsonNode problem = AssistantKit.JSON.readTree(result.getResponse().getContentAsString());
        assertThat(result.getResponse().getContentType()).contains("problem+json");
        assertThat(problem.get("code").asString()).isEqualTo("ai-policy-denied");
        assertThat(problem.get("type").asString()).endsWith("/ai-policy-denied");
        assertThat(kit.llm.calls).isZero();
    }

    @Test
    void streamTrueIs400WhileDisabledAndAMissingOrBadKeyOrBodyIs400() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        String stream = AssistantKit.body("hi").replace("\"stream\":false", "\"stream\":true");

        JsonNode disabled = AssistantKit.JSON.readTree(mvc(kit).perform(request(kit, PATH, stream, UUID.randomUUID()))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
        mvc(kit).perform(request(kit, PATH, AssistantKit.body("hi"), null)).andExpect(status().isBadRequest());
        mvc(kit).perform(request(kit, PATH, AssistantKit.body("hi"), null).header("Idempotency-Key", "nope"))
                .andExpect(status().isBadRequest());
        mvc(kit).perform(request(kit, PATH, "{}", UUID.randomUUID())).andExpect(status().isBadRequest());

        assertThat(disabled.get("code").asString()).isEqualTo("ai-stream-not-available");
        assertThat(kit.llm.calls).isZero();
    }

    @Test
    void anAssistedTurnAtItsTokenCapAnswers403WithTheTurnCapReason() throws Exception {
        // One step of the fake model uses 908 tokens, over this cap.
        AssistantKit kit = new AssistantKit("ASSISTED", true, AssistantKit.properties(false, false, 524288, 900));
        String turn = UUID.randomUUID().toString();

        mvc(kit).perform(request(kit, PATH, AssistantKit.body("a"), UUID.randomUUID(), turn))
                .andExpect(status().isOk());
        MvcResult result = mvc(kit).perform(request(kit, PATH, AssistantKit.body("b"), UUID.randomUUID(), turn))
                .andExpect(status().isForbidden()).andReturn();

        JsonNode problem = AssistantKit.JSON.readTree(result.getResponse().getContentAsString());
        assertThat(problem.get("code").asString()).isEqualTo("ai-policy-denied");
        assertThat(problem.get("params").get("reason").asString()).isEqualTo("TURN_CAP");
        assertThat(result.getResponse().getContentAsString()).contains("turn reached its limit");
        assertThat(kit.llm.calls).isEqualTo(1);
    }

    @Test
    void aStudentKeyFailureAnswers424WithTheReasonAndTheFallbackFlag() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        kit.llm.failure = AssistantException.studentKey("The AI key of the student could not be used",
                "STUDENT_KEY_QUOTA", "SYSTEM");

        MvcResult result = mvc(kit).perform(request(kit, PATH, AssistantKit.body("a"), UUID.randomUUID(),
                UUID.randomUUID().toString())).andExpect(status().isFailedDependency()).andReturn();

        JsonNode problem = AssistantKit.JSON.readTree(result.getResponse().getContentAsString());
        assertThat(problem.get("code").asString()).isEqualTo("ai-student-key");
        assertThat(problem.get("params").get("reason").asString()).isEqualTo("STUDENT_KEY_QUOTA");
        assertThat(problem.get("params").get("next_turn_source").asString()).isEqualTo("SYSTEM");
    }

    @Test
    void theRequestSizeOfTheLevelIsEnforcedForJsonAndForAStream() throws Exception {
        String json = AssistantKit.body("x".repeat(1000));
        String stream = json.replace("\"stream\":false", "\"stream\":true");
        AssistantKit assisted = new AssistantKit("ASSISTED", true, AssistantKit.levelled(false, true));
        AssistantKit agent = new AssistantKit("AGENT", true, AssistantKit.levelled(false, true));

        for (String body : List.of(json, stream)) {
            MvcResult result = mvc(assisted).perform(request(assisted, PATH, body, UUID.randomUUID()))
                    .andExpect(status().isPayloadTooLarge()).andReturn();
            assertThat(AssistantKit.JSON.readTree(result.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("ai-request-too-large");
        }
        mvc(agent).perform(request(agent, PATH, json, UUID.randomUUID())).andExpect(status().isOk());

        assertThat(assisted.llm.calls).isZero();
        assertThat(agent.llm.calls).isEqualTo(1);
    }

    @Test
    void aBodyAboveTheLimitIs413() throws Exception {
        AssistantKit kit = new AssistantKit("ASSISTED", true, AssistantKit.properties(false, false, 200));

        MvcResult result = mvc(kit).perform(request(kit, PATH, AssistantKit.body("x".repeat(400)), UUID.randomUUID()))
                .andExpect(status().isPayloadTooLarge()).andReturn();

        assertThat(AssistantKit.JSON.readTree(result.getResponse().getContentAsString()).get("code").asString())
                .isEqualTo("ai-request-too-large");
        assertThat(kit.llm.calls).isZero();
    }

    @Test
    void theSameKeyWithAnotherBodyIs409() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        UUID key = UUID.randomUUID();
        mvc(kit).perform(request(kit, PATH, AssistantKit.body("one"), key)).andExpect(status().isOk());

        mvc(kit).perform(request(kit, PATH, AssistantKit.body("two"), key)).andExpect(status().isConflict());
    }

    @Test
    void aSessionThatIsNotTheOneOfTheTokenIs403() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        String other = "/api/practical-challenge/assessment/sessions/" + UUID.randomUUID() + "/ai/completions";

        mvc(kit).perform(request(kit, other, AssistantKit.body("hi"), UUID.randomUUID()))
                .andExpect(status().isForbidden());
    }

    @Test
    void phaseThreeStreamWritesTheSseEventsOfContract06() throws Exception {
        AssistantKit kit = new AssistantKit("AGENT", true, AssistantKit.properties(false, true, 524288));
        JsonNodeFactory f = JsonNodeFactory.instance;
        kit.llm.streamEvents = List.of(
                new AssistantLlmClient.StreamEvent("text_delta", f.objectNode().put("step_id", "step_7c9e")
                        .put("text", "You can ")),
                new AssistantLlmClient.StreamEvent("usage", f.objectNode().put("step_id", "step_7c9e")
                        .put("prompt_tokens", 812).put("completion_tokens", 96)),
                new AssistantLlmClient.StreamEvent("end", f.objectNode().put("step_id", "step_7c9e")
                        .put("finish_reason", "stop")));
        String body = AssistantKit.body("hi").replace("\"stream\":false", "\"stream\":true");

        MvcResult result = mvc(kit).perform(request(kit, PATH, body, UUID.randomUUID())).andExpect(status().isOk()).andReturn();

        String sse = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).startsWith("text/event-stream");
        assertThat(sse).contains("event: text_delta\ndata: {\"step_id\":\"step_7c9e\",\"text\":\"You can \"}")
                .contains("event: usage").contains("event: end\ndata: {\"step_id\":\"step_7c9e\","
                        + "\"finish_reason\":\"stop\"}");
    }

    @Test
    void cancelAnswers202ForAKnownStepAnd404ForAnUnknownOne() throws Exception {
        AssistantKit kit = AssistantKit.of("ASSISTED");
        UUID key = UUID.randomUUID();
        mvc(kit).perform(request(kit, PATH, AssistantKit.body("hi"), key)).andExpect(status().isOk());

        mvc(kit).perform(request(kit, PATH + "/step_7c9e/cancel", "", null)).andExpect(status().isAccepted());
        mvc(kit).perform(request(kit, PATH + "/" + key + "/cancel", "", null)).andExpect(status().isAccepted());
        mvc(kit).perform(request(kit, PATH + "/step_zzz/cancel", "", null)).andExpect(status().isNotFound());
        assertThat(kit.llm.cancelled).contains("step_7c9e");
    }
}
