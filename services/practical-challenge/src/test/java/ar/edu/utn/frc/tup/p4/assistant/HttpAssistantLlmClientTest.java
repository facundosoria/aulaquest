package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantLlmClient;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantMessage;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantTool;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.HttpAssistantLlmClient;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HttpAssistantLlmClientTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    private static final UUID KEY = UUID.fromString("7c9e0000-0000-4000-8000-000000000001");

    private HttpAssistantLlmClient client;

    @BeforeEach
    void setUp() {
        ServiceTokenClient tokens = mock(ServiceTokenClient.class);
        when(tokens.token(any(), any(), any(UUID.class))).thenReturn("service-token");
        RestClient http = RestClient.builder().baseUrl(wireMock.baseUrl())
                .requestFactory(new org.springframework.http.client.SimpleClientHttpRequestFactory()).build();
        client = new HttpAssistantLlmClient(http, tokens, AssistantKit.properties(false, true, 1000),
                AssistantKit.JSON);
    }

    private static AssistantLlmClient.StepCall call() {
        return new AssistantLlmClient.StepCall(AssistantKit.ORGANIZATION, "ASSISTED",
                List.of(new AssistantMessage("system", "prompt", null, null),
                        new AssistantMessage("user", "How?", null, null)),
                List.of(new AssistantTool("read_file", AssistantKit.JSON.readTree(
                        "{\"type\":\"function\",\"function\":{\"name\":\"read_file\"}}"))), "REFERENCE",
                AssistantKit.ATTEMPT, AssistantKit.STUDENT, "cohort-1", "PRACTICE", "java", KEY, null, null, null);
    }

    @Test
    void sendsTheContract07BodyAndReadsTheJsonAnswer() {
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"step_id\":\"step_7c9e\","
                        + "\"content\":\"You can use entrySet()\",\"code_fragments\":[{\"language\":\"java\","
                        + "\"lines\":1,\"fingerprint\":\"sha256:9f2a\",\"normalized_fingerprint\":\"sha256:11bc\"}],"
                        + "\"tool_calls\":[{\"id\":\"c1\",\"name\":\"read_file\",\"arguments\":\"{}\"},"
                        + "{\"id\":\"c2\",\"function\":{\"name\":\"search\",\"arguments\":{\"query\":\"x\"}}}],"
                        + "\"intent_label\":\"asks_how_to\",\"finish_reason\":\"tool_calls\",\"usage\":{"
                        + "\"prompt_tokens\":812,\"completion_tokens\":96,\"latency_ms\":4210}}")));

        AssistantStepResult result = client.step(call());

        assertThat(result.stepId()).isEqualTo("step_7c9e");
        assertThat(result.codeFragments().get(0).normalizedFingerprint()).isEqualTo("sha256:11bc");
        assertThat(result.toolCalls()).hasSize(2);
        assertThat(result.toolCalls().get(1).name()).isEqualTo("search");
        assertThat(result.toolCalls().get(1).arguments()).contains("query");
        assertThat(result.promptTokens()).isEqualTo(812);
        assertThat(result.latencyMs()).isEqualTo(4210);
        wireMock.verify(postRequestedFor(urlPathEqualTo("/api/llm/assistant/steps"))
                .withQueryParam("organization_id", equalTo(AssistantKit.ORGANIZATION.toString()))
                .withHeader("Authorization", equalTo("Bearer service-token"))
                .withHeader("Idempotency-Key", equalTo(KEY.toString()))
                .withRequestBody(matchingJsonPath("$.assistance", equalTo("ASSISTED")))
                .withRequestBody(matchingJsonPath("$.expected_solution", equalTo("REFERENCE")))
                .withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("system")))
                .withRequestBody(matchingJsonPath("$.tools[0].name", equalTo("read_file")))
                .withRequestBody(matchingJsonPath("$.attempt_context.attempt_mode", equalTo("PRACTICE")))
                .withRequestBody(matchingJsonPath("$.attempt_context.course_id", equalTo("cohort-1")))
                .withRequestBody(matchingJsonPath("$.attempt_context.language", equalTo("java"))));
    }

    @Test
    void translatesTheOpenAiShapeToTheFlatShapeOfContract07() {
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"step_id\":\"s\",\"content\":\"\"}")));
        var tool = new AssistantTool("apply_patch", AssistantKit.JSON.readTree("{\"type\":\"function\","
                + "\"function\":{\"name\":\"apply_patch\",\"description\":\"Apply a unified diff\","
                + "\"parameters\":{\"type\":\"object\",\"required\":[\"path\"]}}}"));
        var calls = AssistantKit.JSON.readTree("[{\"id\":\"call_1\",\"type\":\"function\",\"function\":"
                + "{\"name\":\"read_file\",\"arguments\":\"{\\\"path\\\":\\\"src/Main.java\\\"}\"}}]");
        var call = new AssistantLlmClient.StepCall(AssistantKit.ORGANIZATION, "AGENT", List.of(
                new AssistantMessage("assistant", "", calls, null),
                new AssistantMessage("tool", "<file text>", null, "call_1")), List.of(tool), null,
                AssistantKit.ATTEMPT, AssistantKit.STUDENT, null, "PRACTICE", null, KEY, null, null, null);

        client.step(call);

        wireMock.verify(postRequestedFor(urlPathEqualTo("/api/llm/assistant/steps"))
                .withRequestBody(matchingJsonPath("$.tools[0].name", equalTo("apply_patch")))
                .withRequestBody(matchingJsonPath("$.tools[0].description", equalTo("Apply a unified diff")))
                .withRequestBody(matchingJsonPath("$.tools[0].parameters.required[0]", equalTo("path")))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.notMatching(".*\"function\".*"))
                .withRequestBody(matchingJsonPath("$.messages[0].tool_calls[0].name", equalTo("read_file")))
                .withRequestBody(matchingJsonPath("$.messages[0].tool_calls[0].arguments",
                        equalTo("{\"path\":\"src/Main.java\"}")))
                .withRequestBody(matchingJsonPath("$.messages[1].tool_call_id", equalTo("call_1"))));
    }

    @Test
    void mapsQuotaAndServerFailures() {
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse().withStatus(429)
                .withHeader("Retry-After", "30")));

        assertThatThrownBy(() -> client.step(call())).isInstanceOfSatisfying(AssistantException.class, failure -> {
            assertThat(failure.status()).isEqualTo(429);
            assertThat(failure.slug()).isEqualTo("ai-quota-exceeded");
            assertThat(failure.retryAfter()).isEqualTo("30");
        });
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse().withStatus(503)));
        assertThatThrownBy(() -> client.step(call())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.slug()).isEqualTo("ai-upstream-error"));
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("[]")));
        assertThatThrownBy(() -> client.step(call())).isInstanceOf(AssistantException.class);
    }

    private static final String STEPS = "/api/llm/assistant/steps";

    private static AssistantLlmClient.StepCall studentCall() {
        return new AssistantLlmClient.StepCall(AssistantKit.ORGANIZATION, "ASSISTED",
                List.of(new AssistantMessage("user", "How?", null, null)), List.of(), null, AssistantKit.ATTEMPT,
                AssistantKit.STUDENT, "cohort-1", "PRACTICE", null, KEY, "turn-1", "STUDENT_ONLY", null);
    }

    private static void stubProblem(int status, String body) {
        wireMock.stubFor(post(urlPathEqualTo(STEPS)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/problem+json").withBody(body)));
    }

    @Test
    void sendsTheTurnAndTheFrozenStudentKeyModeAndOmitsThemWhenAbsent() {
        wireMock.stubFor(post(urlPathEqualTo(STEPS)).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"step_id\":\"s\",\"content\":\"\"}")));

        client.step(studentCall());
        client.step(call());

        wireMock.verify(1, postRequestedFor(urlPathEqualTo(STEPS))
                .withRequestBody(matchingJsonPath("$.attempt_context.turn_id", equalTo("turn-1")))
                .withRequestBody(matchingJsonPath("$.attempt_context.student_key_mode", equalTo("STUDENT_ONLY"))));
        wireMock.verify(1, postRequestedFor(urlPathEqualTo(STEPS))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.notMatching(".*turn_id.*"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.notMatching(".*student_key_mode.*")));
    }

    @Test
    void sendsTheFrozenTokenCapInTheAttemptContextAndOmitsItWhenNull() {
        wireMock.stubFor(post(urlPathEqualTo(STEPS)).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"step_id\":\"s\",\"content\":\"\"}")));
        var capped = new AssistantLlmClient.StepCall(AssistantKit.ORGANIZATION, "SOCRATIC_TUTOR",
                List.of(new AssistantMessage("user", "How?", null, null)), List.of(), null, AssistantKit.ATTEMPT,
                AssistantKit.STUDENT, "cohort-1", "PRACTICE", null, KEY, "turn-1", "STUDENT_ONLY", 4000);

        client.step(capped);
        client.step(studentCall());

        wireMock.verify(1, postRequestedFor(urlPathEqualTo(STEPS))
                .withRequestBody(matchingJsonPath("$.attempt_context.token_cap", equalTo("4000"))));
        wireMock.verify(1, postRequestedFor(urlPathEqualTo(STEPS))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.notMatching(".*token_cap.*")));
    }

    @Test
    void aStudentKeyFailureIsForwardedByReasonAndNeverAsTheQuota() {
        for (String reason : List.of("STUDENT_KEY_REQUIRED", "STUDENT_KEY_INVALID", "STUDENT_KEY_QUOTA",
                "STUDENT_KEY_FAILED", "STUDENT_KEY_CHANGED", "STUDENT_KEY_SUSPENDED")) {
            stubProblem(424, "{\"title\":\"Failed Dependency\",\"status\":424,\"code\":\"LLM_STUDENT_KEY\","
                    + "\"reason\":\"" + reason + "\",\"next_turn_source\":\"SYSTEM\"}");

            assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                    failure -> {
                        assertThat(failure.status()).isEqualTo(424);
                        assertThat(failure.slug()).isEqualTo("ai-student-key");
                        assertThat(failure.reason()).isEqualTo(reason);
                        assertThat(failure.nextTurnSource()).isEqualTo("SYSTEM");
                    });
        }
    }

    @Test
    void anUnknown424IsAnUpstreamError() {
        stubProblem(424, "{\"code\":\"LLM_STUDENT_KEY\",\"reason\":\"STUDENT_KEY_UNKNOWN\"}");
        assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.slug()).isEqualTo("ai-upstream-error"));
        stubProblem(424, "not json");
        assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.slug()).isEqualTo("ai-upstream-error"));
        stubProblem(424, "");
        assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.status()).isEqualTo(502));
    }

    @Test
    void aQuotaOfThePlatformStaysAQuotaEvenWithAStudentKeyReasonInTheBody() {
        stubProblem(429, "{\"reason\":\"STUDENT_KEY_QUOTA\"}");

        assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.slug()).isEqualTo("ai-quota-exceeded"));
    }

    @Test
    void aStudentKeyFailureOpeningTheStreamIsForwardedByReason() {
        stubProblem(424, "{\"code\":\"LLM_STUDENT_KEY\",\"reason\":\"STUDENT_KEY_REQUIRED\","
                + "\"next_turn_source\":\"NONE\"}");

        assertThatThrownBy(() -> client.stream(studentCall(), event -> { }))
                .isInstanceOfSatisfying(AssistantException.class, failure -> {
                    assertThat(failure.slug()).isEqualTo("ai-student-key");
                    assertThat(failure.reason()).isEqualTo("STUDENT_KEY_REQUIRED");
                    assertThat(failure.nextTurnSource()).isEqualTo("NONE");
                });
    }

    @Test
    void mapsAllFunctionAndTokenCapErrorsByCodeAndStatus() {
        for (String[] row : List.of(
                new String[]{"LLM_FUNCTION_DISABLED", "FUNCTION_DISABLED"},
                new String[]{"LLM_FUNCTION_TEACHER_KEY_ONLY", "FUNCTION_TEACHER_KEY_ONLY"},
                new String[]{"LLM_FUNCTION_MODERATOR_UNAVAILABLE", "MODERATOR_UNAVAILABLE"},
                new String[]{"LLM_ASSISTANT_CLASSIFIER_UNAVAILABLE", "ASSISTANT_CLASSIFIER_UNAVAILABLE"})) {
            stubProblem(409, "{\"code\":\"" + row[0] + "\"}");
            assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                    failure -> { assertThat(failure.slug()).isEqualTo("ai-function-unavailable");
                        assertThat(failure.reason()).isEqualTo(row[1]); });
        }
        stubProblem(409, "{\"code\":\"LLM_ASSISTANT_TOKEN_CAP_REACHED\",\"used_tokens\":5200,"
                + "\"cap_tokens\":5000,\"assistance\":\"AGENT\"}");
        assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                failure -> { assertThat(failure.slug()).isEqualTo("ai-token-cap-reached");
                    assertThat(failure.params()).containsEntry("used_tokens", 5200L).containsEntry("cap_tokens", 5000L)
                            .containsEntry("assistance", "AGENT"); });
        stubProblem(409, "{\"code\":\"LLM_REQUEST_IN_PROGRESS\"}");
        assertThatThrownBy(() -> client.step(studentCall())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.slug()).isEqualTo("ai-upstream-error"));
    }

    @Test
    void readsProviderModelAndCredentialScopeAndLeavesThemNullWhenAbsent() {
        wireMock.stubFor(post(urlPathEqualTo(STEPS)).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"step_id\":\"s\",\"content\":\"hi\","
                        + "\"provider\":\"openai\",\"model\":\"gpt-x\",\"credential_scope\":\"STUDENT\"}")));
        AssistantStepResult named = client.step(studentCall());
        assertThat(named.provider()).isEqualTo("openai");
        assertThat(named.model()).isEqualTo("gpt-x");
        assertThat(named.credentialScope()).isEqualTo("STUDENT");

        wireMock.stubFor(post(urlPathEqualTo(STEPS)).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody("{\"step_id\":\"s\",\"content\":\"hi\"}")));
        AssistantStepResult plain = client.step(studentCall());
        assertThat(plain.provider()).isNull();
        assertThat(plain.model()).isNull();
        assertThat(plain.credentialScope()).isNull();
    }

    private static void assertRejection(Runnable call, String slug, java.util.Map<String, Object> params) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AssistantException.class, failure -> {
            assertThat(failure.status()).isEqualTo(422);
            assertThat(failure.slug()).isEqualTo(slug);
            assertThat(failure.params()).containsExactlyInAnyOrderEntriesOf(params);
        });
    }

    @Test
    void aTooLongConversationIsForwardedAs422WithItsLimitsOnBothPaths() {
        stubProblem(422, "{\"status\":422,\"code\":\"VALIDATION_TOO_LONG\",\"detail\":\"x\","
                + "\"params\":{\"max\":40,\"count\":57,\"secret\":\"leak\"}}");

        assertRejection(() -> client.step(call()), "ai-conversation-too-long",
                java.util.Map.of("max", 40L, "count", 57L));
        assertRejection(() -> client.stream(call(), event -> { }), "ai-conversation-too-long",
                java.util.Map.of("max", 40L, "count", 57L));
    }

    @Test
    void theDeployedTooManyMessagesAnswerAndATooLargeRequestAreClassifiedAsTooLong() {
        stubProblem(422, "{\"code\":\"VALIDATION_INVALID_VALUE\",\"detail\":\"messages debe terminar en un "
                + "mensaje del usuario o un resultado de tool\",\"params\":{\"max\":40}}");
        assertRejection(() -> client.step(call()), "ai-conversation-too-long", java.util.Map.of("max", 40L));

        stubProblem(422, "{\"code\":\"VALIDATION_INVALID_VALUE\",\"detail\":\"El pedido supera el tama\u00f1o "
                + "m\u00e1ximo\",\"params\":{\"max_chars\":100000,\"chars\":150000}}");
        assertRejection(() -> client.stream(call(), event -> { }), "ai-conversation-too-long",
                java.util.Map.of("max_chars", 100000L, "chars", 150000L));
    }

    @Test
    void anyOtherValidationErrorIsForwardedAsRequestRejectedWithoutUpstreamText() {
        stubProblem(422, "{\"code\":\"VALIDATION_REQUIRED\",\"detail\":\"assistance es obligatorio\"}");

        assertRejection(() -> client.step(call()), "ai-request-rejected", java.util.Map.of());
        assertRejection(() -> client.stream(call(), event -> { }), "ai-request-rejected", java.util.Map.of());
        assertThatThrownBy(() -> client.step(call())).hasMessageNotContaining("assistance");
    }

    @Test
    void aBadRequestIsForwardedOnlyWithACatalogCodeAndOtherFailuresStayUpstream() {
        stubProblem(400, "{\"code\":\"VALIDATION_INVALID_VALUE\"}");
        assertRejection(() -> client.step(call()), "ai-request-rejected", java.util.Map.of());

        stubProblem(400, "bad request");
        assertThatThrownBy(() -> client.step(call())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.slug()).isEqualTo("ai-upstream-error"));
        assertThatThrownBy(() -> client.stream(call(), event -> { })).isInstanceOfSatisfying(
                AssistantException.class, failure -> assertThat(failure.status()).isEqualTo(502));
        stubProblem(500, "{\"code\":\"VALIDATION_TOO_LONG\"}");
        assertThatThrownBy(() -> client.step(call())).isInstanceOfSatisfying(AssistantException.class,
                failure -> assertThat(failure.slug()).isEqualTo("ai-upstream-error"));
    }

    @Test
    void readsTheSseStreamOfContract07InOrder() {
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).withHeader("Accept",
                equalTo("text/event-stream")).willReturn(aResponse().withHeader("Content-Type", "text/event-stream")
                        .withBody("event: text_delta\ndata: {\"step_id\":\"step_7c9e\",\"text\":\"You can \"}\n\n"
                                + "event: tool_call\ndata: {\"step_id\":\"step_7c9e\",\"tool_call\":{\"id\":\"c1\","
                                + "\"name\":\"read_file\",\"arguments\":\"{}\"}}\n\n"
                                + "event: usage\ndata: {\"prompt_tokens\":8,\"completion_tokens\":2}\n\n"
                                + "event: end\ndata: {\"finish_reason\":\"stop\"}\n\n")));
        List<String> names = new ArrayList<>();

        client.stream(call(), event -> names.add(event.event() + ":" + event.data().size()));

        assertThat(names).containsExactly("text_delta:2", "tool_call:2", "usage:2", "end:1");
    }

    @Test
    void aConsumerThatCancelsStopsTheReadAndAStreamFailureIsMapped() {
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse()
                .withHeader("Content-Type", "text/event-stream")
                .withBody("event: text_delta\ndata: {\"text\":\"a\"}\n\nevent: end\ndata: {}\n\n")));

        assertThatThrownBy(() -> client.stream(call(), event -> {
            throw new AssistantLlmClient.StreamCancelled();
        })).isInstanceOf(AssistantLlmClient.StreamCancelled.class);
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse().withStatus(429)));
        assertThatThrownBy(() -> client.stream(call(), event -> { }))
                .isInstanceOfSatisfying(AssistantException.class,
                        failure -> assertThat(failure.status()).isEqualTo(429));
        wireMock.stubFor(post(urlPathEqualTo("/api/llm/assistant/steps")).willReturn(aResponse().withStatus(500)));
        assertThatThrownBy(() -> client.stream(call(), event -> { })).isInstanceOf(AssistantException.class);
    }

    @Test
    void cancelDeletesTheStepOnTheLlmAndNeverFails() {
        wireMock.stubFor(delete(urlPathEqualTo("/api/llm/assistant/steps/step_7c9e")).willReturn(aResponse()
                .withStatus(204)));

        client.cancel(AssistantKit.ORGANIZATION, "step_7c9e");
        wireMock.stubFor(delete(urlPathEqualTo("/api/llm/assistant/steps/step_gone")).willReturn(aResponse()
                .withStatus(500)));
        client.cancel(AssistantKit.ORGANIZATION, "step_gone");

        wireMock.verify(deleteRequestedFor(urlPathEqualTo("/api/llm/assistant/steps/step_7c9e"))
                .withHeader("Authorization", equalTo("Bearer service-token")));
    }

    @Test
    void thePropertiesDefaultAndValidate() {
        AssistantProperties defaults = new AssistantProperties(false, false, "tpi-assistant", 1, 1, 1, 1, List.of(),
                List.of(), 1, java.time.Duration.ofSeconds(1), 1, null, null, 20000);

        assertThat(defaults.http().stepsPath()).isEqualTo("/api/llm/assistant/steps");
        assertThat(defaults.http().scope()).isEqualTo("llm.assistant.step");
        assertThatThrownBy(() -> new AssistantProperties(false, false, "m", 0, 1, 1, 1, List.of(), List.of(), 1,
                java.time.Duration.ofSeconds(1), 1, null, null, 20000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantProperties(false, false, "m", 1, 1, 1, 1, List.of(), List.of(), 1,
                java.time.Duration.ZERO, 1, null, null, 20000)).isInstanceOf(IllegalArgumentException.class);
    }
}
