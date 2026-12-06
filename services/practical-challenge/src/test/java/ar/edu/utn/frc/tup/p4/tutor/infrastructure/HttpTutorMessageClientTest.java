package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskPolicy;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorResultUncertainException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HttpTutorMessageClientTest {

    private static final String INTERACTIONS_PATH = "/api/llm/tutor/interactions";
    private static final String CONVERSATIONS_PATH = "/api/llm/tutor/conversations";
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final String INTERACTIONS_URL = INTERACTIONS_PATH + "?organization_id=" + ORGANIZATION;
    private static final String CONVERSATIONS_URL = CONVERSATIONS_PATH + "?organization_id=" + ORGANIZATION;
    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String CHALLENGE_ID = "c937b369-6e98-4433-94be-c3bc40908841";
    private static final String CONVERSATION_ID = "349f7278-563e-45e6-8013-60158b129a65";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private HttpTutorMessageClient client;
    private PersistedOrganizationLookup organizations;
    private AtomicReference<String> serviceToken;

    @BeforeEach
    void buildsTheClient() {
        RestClient http = RestClient.builder().baseUrl(wireMock.baseUrl())
                .requestFactory(new SimpleClientHttpRequestFactory()).build();
        serviceToken = new AtomicReference<>("test-service-token");
        ServiceTokenClient tokenClient = new ServiceTokenClient(
                (audience, scopes, actor, organizationId) -> serviceToken.get());
        TutorClientProperties tutorProperties = new TutorClientProperties(
                INTERACTIONS_PATH, CONVERSATIONS_PATH, null, "llm-service", "llm.tutor.interact",
                Duration.ofSeconds(1), Duration.ofSeconds(30));
        organizations = mock(PersistedOrganizationLookup.class);
        when(organizations.ofAttemptInChallenge(ATTEMPT_ID, CHALLENGE_ID)).thenReturn(Optional.of(ORGANIZATION));
        client = new HttpTutorMessageClient(http, tokenClient, tutorProperties, organizations);
    }

    @Test
    void sendsTheCanonicalFirstInteractionThroughTheGatewayWithoutTrustedHeaders() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .withHeader("Idempotency-Key", matching("[0-9a-f-]{36}"))
                .withHeader("X-Principal-Type", absent())
                .withHeader("X-Service-Id", absent())
                .withHeader("X-Service-Scopes", absent())
                .withHeader("X-Delegated-User", absent())
                .withHeader("Accept-Language", absent())
                .withRequestBody(matchingJsonPath("$.attempt_id", equalTo("8be1f600-32c8-4526-8a9f-8f16982bc33c")))
                .withRequestBody(matchingJsonPath("$.challenge_id", equalTo("c937b369-6e98-4433-94be-c3bc40908841")))
                .withRequestBody(matchingJsonPath("$.course_cohort_id", equalTo("0d4680bb-8249-4c33-b468-307b55bd0031")))
                .withRequestBody(matchingJsonPath("$.learner_id", equalTo("b5d151f1-9f08-45fd-b067-3bb163021b10")))
                .withRequestBody(matchingJsonPath("$.message", equalTo("How should I start?")))
                .withRequestBody(matchingJsonPath("$.risk_level", equalTo("medium")))
                .withRequestBody(matchingJsonPath("$.conversacion_id", absent()))
                .withRequestBody(matchingJsonPath("$.expected_solution", absent()))
                .withRequestBody(matchingJsonPath("$.current_code", absent()))
                .willReturn(okJson("""
                        {"message":"Start with a small example.","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        TutorMessage response = client.sendMessage(firstCommand());

        assertThat(response).isEqualTo(new TutorMessage("Start with a small example.",
                TutorState.COMPLETED, CONVERSATION_ID));
    }

    @Test
    void sendsTheExerciseContextOnlyWhenTheTurnHasIt() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.challenge_context.statement", equalTo("Implement sum.")))
                .withRequestBody(matchingJsonPath("$.challenge_context.language", equalTo("Java")))
                .withRequestBody(matchingJsonPath("$.challenge_context.files[0].path", equalTo("src/Calc.java")))
                .withRequestBody(matchingJsonPath("$.challenge_context.files[0].content", matching(".*return 0.*")))
                .willReturn(okJson("""
                        {"message":"Think about the inputs.","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));
        var context = new TutorChallengeContext("Implement sum.", "Java",
                List.of(new TutorChallengeContext.CodeFile("src/Calc.java", "int sum(int a, int b) { return 0; }")));

        TutorMessage response = client.sendMessage(firstCommand().withChallengeContext(context));

        assertThat(response.message()).isEqualTo("Think about the inputs.");
    }

    @Test
    void aPlainTurnSendsNoContext() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.challenge_context", absent()))
                .willReturn(okJson("""
                        {"message":"ok","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        assertThat(client.sendMessage(firstCommand()).message()).isEqualTo("ok");
    }

    @Test
    void forwardsAcceptLanguageHeaderWhenProvided() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .withHeader("Accept-Language", equalTo("es"))
                .willReturn(okJson("""
                        {"message":"Ejemplo en español.","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        TutorMessageCommand command = new TutorMessageCommand(
                "8be1f600-32c8-4526-8a9f-8f16982bc33c",
                "c937b369-6e98-4433-94be-c3bc40908841",
                "0d4680bb-8249-4c33-b468-307b55bd0031",
                "b5d151f1-9f08-45fd-b067-3bb163021b10",
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                TutorRiskLevel.MEDIUM,
                "¿Cómo empiezo?",
                null, null, "es");

        TutorMessage response = client.sendMessage(command);

        assertThat(response).isEqualTo(new TutorMessage("Ejemplo en español.",
                TutorState.COMPLETED, CONVERSATION_ID));
    }

    @Test
    void omitsAcceptLanguageHeaderWhenBlank() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .withHeader("Accept-Language", absent())
                .willReturn(okJson("""
                        {"message":"Default language example.","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        TutorMessageCommand command = new TutorMessageCommand(
                "8be1f600-32c8-4526-8a9f-8f16982bc33c",
                "c937b369-6e98-4433-94be-c3bc40908841",
                "0d4680bb-8249-4c33-b468-307b55bd0031",
                "b5d151f1-9f08-45fd-b067-3bb163021b10",
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                TutorRiskLevel.MEDIUM,
                "How to start?",
                null, null, "   ");

        TutorMessage response = client.sendMessage(command);

        assertThat(response).isEqualTo(new TutorMessage("Default language example.",
                TutorState.COMPLETED, CONVERSATION_ID));
    }

    @ParameterizedTest
    @CsvSource({
        "CODE_COMPLETION,high",
        "BUG_HUNTING,high",
        "ALGORITHMS_WITH_AUTOMATIC_TESTS,medium",
        "REFACTORING,medium",
        "ARCHITECTURE_AND_MICROSERVICES_MODELING,medium",
        "TIMED_HACKATHON,medium",
        "VIRTUAL_PEER_CODE_REVIEW,low"
    })
    void sendsTheRiskDerivedFromEachChallengeModality(ChallengeType modality, String wireRisk) {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.risk_level", equalTo(wireRisk)))
                .withRequestBody(matchingJsonPath("$.modality", absent()))
                .willReturn(okJson("""
                        {"message":"Consider the constraints.","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        TutorMessage response = client.sendMessage(command(modality, TutorRiskPolicy.riskFor(modality)));

        assertThat(response.state()).isEqualTo(TutorState.COMPLETED);
        wireMock.verify(1, postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.risk_level", equalTo(wireRisk))));
    }

    @Test
    void rejectsMissingRiskBeforeAnyNetworkCall() {
        assertThatThrownBy(() -> client.sendMessage(command(ChallengeType.BUG_HUNTING, null)))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("riskLevel is required by the LLM contract");

        wireMock.verify(0, postRequestedFor(urlEqualTo(INTERACTIONS_URL)));
    }

    @Test
    void acceptsAdditiveProviderMetadata() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Safe answer","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65",
                 "origin":"guardrail_output","incident_reason":"codigo_reemplazado"}
                """)));
        assertThat(client.sendMessage(firstCommand())).isEqualTo(new TutorMessage("Safe answer",
                TutorState.COMPLETED, CONVERSATION_ID, "guardrail_output", "codigo_reemplazado"));
    }

    @Test
    void readsTheTokensTheLlmServiceReportedForTheTurn() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Safe answer","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65",
                 "origin":"model","usage":{"prompt_tokens":812,"completion_tokens":64}}
                """)));
        assertThat(client.sendMessage(firstCommand())).isEqualTo(new TutorMessage("Safe answer",
                TutorState.COMPLETED, CONVERSATION_ID, "model", null, new TutorMessage.Usage(812L, 64L)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"completion_tokens\":7}|0|7",
            "{\"prompt_tokens\":null,\"completion_tokens\":7}|0|7",
            "{\"prompt_tokens\":5}|5|0",
            "{\"prompt_tokens\":5,\"completion_tokens\":null}|5|0",
            "{}|0|0"})
    void aPartialUsageNeverCostsTheStudentTheAnswerAndTheMissingSideCountsAsZero(String usage, long prompt,
                                                                               long completion) {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Safe answer","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65",
                 "origin":"model","usage":%s}
                """.formatted(usage))));
        assertThat(client.sendMessage(firstCommand())).isEqualTo(new TutorMessage("Safe answer",
                TutorState.COMPLETED, CONVERSATION_ID, "model", null, new TutorMessage.Usage(prompt, completion)));
        wireMock.verify(1, postRequestedFor(urlEqualTo(INTERACTIONS_URL)));
    }

    @Test
    void leavesTheUsageEmptyWhenTheLlmServiceSendsNone() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Safe answer","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65","origin":"model"}
                """)));
        assertThat(client.sendMessage(firstCommand()).usage()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"model,", "guardrail_input,jailbreak", "guardrail_input,intent_asks_solution",
        "guardrail_input,intent_manipulation", "guardrail_input,intent_off_topic", "guardrail_input,intent_offensive",
        "guardrail_output,fuga_solucion", "model,codigo_oculto", "unavailable,provider_unavailable",
        "rules,provider_unavailable"})
    void retainsOnlySuppliedMetadataWithoutChangingState(String origin, String reason) {
        token("token-1");
        String incident = reason == null ? "null" : "\"" + reason + "\"";
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Safe answer","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65",
                 "origin":"%s","incident_reason":%s}
                """.formatted(origin, incident))));
        assertThat(client.sendMessage(firstCommand())).isEqualTo(new TutorMessage("Safe answer",
                TutorState.COMPLETED, CONVERSATION_ID, origin, reason));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"origin\":\"private diagnostic\""})
    void rejectsUnagreedMetadataWithoutExposingProviderValues(String metadata) {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Safe answer","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65",%s}
                """.formatted(metadata))));
        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("The LLM tutor returned invalid evidence metadata");
    }

    @ParameterizedTest
    @ValueSource(strings = {"future_reason", "private diagnostic that exceeds the database column length"})
    void acceptsFutureIncidentReasonsWithoutRetainingProviderDiagnostics(String reason) {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Safe answer","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65",
                 "origin":"guardrail_output","incident_reason":"%s"}
                """.formatted(reason))));
        assertThat(client.sendMessage(firstCommand())).isEqualTo(new TutorMessage("Safe answer",
                TutorState.COMPLETED, CONVERSATION_ID, "guardrail_output", "unclassified"));
    }

    @Test
    void reusesTheReturnedConversationIdOnSubsequentTurns() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.conversacion_id", equalTo(CONVERSATION_ID)))
                .willReturn(okJson("""
                        {"message":"Now check the boundary condition.","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        TutorMessage response = client.sendMessage(new TutorMessageCommand(
                "8be1f600-32c8-4526-8a9f-8f16982bc33c",
                "c937b369-6e98-4433-94be-c3bc40908841",
                "0d4680bb-8249-4c33-b468-307b55bd0031",
                "b5d151f1-9f08-45fd-b067-3bb163021b10",
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.MEDIUM,
                "What about the boundary?",
                CONVERSATION_ID, null));

        assertThat(response).isEqualTo(new TutorMessage("Now check the boundary condition.",
                TutorState.COMPLETED, CONVERSATION_ID));
    }

    @Test
    void returnsUnavailableStateAsValidResponseAndGeneratesANewKeyWhenRetrying() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .willReturn(okJson("""
                        {"message":"The tutor is temporarily unavailable.","state":"unavailable",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        TutorMessage first = client.sendMessage(firstCommand());
        TutorMessage retry = client.sendMessage(firstCommand());

        assertThat(first.state()).isEqualTo(TutorState.UNAVAILABLE);
        assertThat(retry.state()).isEqualTo(TutorState.UNAVAILABLE);
        List<ServeEvent> interactions = wireMock.getAllServeEvents().stream()
                .filter(event -> INTERACTIONS_URL.equals(event.getRequest().getUrl()))
                .toList();
        assertThat(interactions).hasSize(2);
        assertThat(interactions.get(0).getRequest().getHeader("Idempotency-Key"))
                .isNotEqualTo(interactions.get(1).getRequest().getHeader("Idempotency-Key"));
    }

    @Test
    void retriesUnauthorizedWithTheSameTokenAndKeepsTheSameIdempotencyKey() {
        token("expired-token");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("interaction-retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retry")
                .withHeader("Authorization", equalTo("Bearer expired-token"))
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("interaction-retry")
                .whenScenarioStateIs("retry")
                .withHeader("Authorization", equalTo("Bearer expired-token"))
                .willReturn(okJson("""
                        {"message":"Try decomposing it.","state":"blocked",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        TutorMessageCommand safe = command(ChallengeType.BUG_HUNTING, TutorRiskLevel.HIGH);
        TutorMessage response = client.sendMessage(new TutorMessageCommand(safe.attemptId(), safe.challengeId(),
                safe.courseCohortId(), safe.learnerId(), safe.modality(), safe.riskLevel(), safe.content(),
                safe.conversationId(), "Private teacher reference"));

        assertThat(response.state()).isEqualTo(TutorState.BLOCKED);
        List<ServeEvent> interactions = wireMock.getAllServeEvents().stream()
                .filter(event -> INTERACTIONS_URL.equals(event.getRequest().getUrl()))
                .toList();
        assertThat(interactions).hasSize(2);
        assertThat(interactions.get(0).getRequest().getHeader("Idempotency-Key"))
                .isEqualTo(interactions.get(1).getRequest().getHeader("Idempotency-Key"));
        assertThat(interactions.get(0).getRequest().getBodyAsString())
                .isEqualTo(interactions.get(1).getRequest().getBodyAsString());
        wireMock.verify(2, postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.risk_level", equalTo("high")))
                .withRequestBody(matchingJsonPath("$.expected_solution", equalTo("Private teacher reference"))));
    }

    @Test
    void unauthorizedEvictsTheExactServiceOrganizationIdentityBeforeRetrying() {
        ServiceTokenClient tokens = mock(ServiceTokenClient.class);
        when(tokens.token("llm-service", "llm.tutor.interact", ORGANIZATION)).thenReturn("expired", "fresh");
        RestClient http = RestClient.builder().baseUrl(wireMock.baseUrl())
                .requestFactory(new SimpleClientHttpRequestFactory()).build();
        TutorClientProperties tutorProperties = new TutorClientProperties(
                INTERACTIONS_PATH, CONVERSATIONS_PATH, null, "llm-service", "llm.tutor.interact",
                Duration.ofSeconds(1), Duration.ofSeconds(30));
        client = new HttpTutorMessageClient(http, tokens, tutorProperties, organizations);
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("evicted")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retried")
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("evicted")
                .whenScenarioStateIs("retried")
                .willReturn(okJson("""
                        {"message":"Try decomposing it.","state":"completed",
                         "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                        """)));

        assertThat(client.sendMessage(firstCommand()).state()).isEqualTo(TutorState.COMPLETED);

        verify(tokens).invalidate("llm-service", "llm.tutor.interact", ORGANIZATION);
        wireMock.verify(2, postRequestedFor(urlEqualTo(INTERACTIONS_URL)));
    }

    @Test
    void doesNotRefreshTokenOn403MissingDelegatedIdentity() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .willReturn(aResponse()
                        .withStatus(403)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("""
                                {"type":"about:blank","title":"Forbidden","status":403,
                                 "detail":"Identidad delegada ausente"}
                                """)));

        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOf(TutorServiceUnavailableException.class)
                .hasMessage("The LLM tutor call failed");

        wireMock.verify(1, postRequestedFor(urlEqualTo(INTERACTIONS_URL)));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 409, 422, 503})
    void mapsProblemJsonAndUpstreamFailuresToTheStableDomainError(int status) {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"status\":" + status + "}")));

        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOf(TutorServiceUnavailableException.class)
                .hasMessage("The LLM tutor call failed");
    }

    @Test
    void rejects200ResponsesWithMissingContractFields() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .willReturn(okJson("{\"message\":\"\",\"state\":\"completed\"}")));

        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("The LLM tutor returned an invalid response");
    }

    @Test
    void preservesQuotaRetryAfterAndTheCallerRequestKey() {
        token("token-1");
        UUID requestKey = UUID.randomUUID();
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "60")));

        assertThatThrownBy(() -> client.sendMessage(firstCommand(), requestKey))
                .isInstanceOfSatisfying(TutorUsageLimitReachedException.class,
                        failure -> assertThat(failure.retryAfter()).isEqualTo("60"));

        wireMock.verify(1, postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withHeader("Idempotency-Key", equalTo(requestKey.toString())));
    }

    @Test
    void generatesAnUpstreamKeyWhenAnInternalCallerOmitsIt() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Try a small example","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                """)));
        assertThat(client.sendMessage(firstCommand(), null).state()).isEqualTo(TutorState.COMPLETED);
        wireMock.verify(1, postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withHeader("Idempotency-Key", matching("[0-9a-f-]{36}")));
    }

    @Test
    void aQuotaRejectionAfterAnUnauthorizedRetryKeepsTheSuppressedUnauthorized() {
        token("expired");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("quota-after-401")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("quota-after-401")
                .whenScenarioStateIs("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "60")));

        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOfSatisfying(TutorUsageLimitReachedException.class, failure -> {
                    assertThat(failure.retryAfter()).isEqualTo("60");
                    assertThat(failure.getSuppressed()).hasSize(1);
                    assertThat(failure.getSuppressed()[0])
                            .isInstanceOf(HttpClientErrorException.Unauthorized.class);
                });
    }

    @Test
    void anUpstreamFailureAfterAnUnauthorizedRetryStaysUnavailableWithTheSuppressedUnauthorized() {
        token("expired");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("server-error-after-401")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("server-error-after-401")
                .whenScenarioStateIs("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOfSatisfying(TutorResultUncertainException.class, failure -> {
                    assertThat(failure.getCause().getSuppressed()).hasSize(1);
                    assertThat(failure.getCause().getSuppressed()[0])
                            .isInstanceOf(HttpClientErrorException.Unauthorized.class);
                });
    }

    @Test
    void aConnectionFailureAfterAnUnauthorizedRetryStaysUnavailableWithTheSuppressedUnauthorized() {
        token("expired");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("connection-after-401")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL))
                .inScenario("connection-after-401")
                .whenScenarioStateIs("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOfSatisfying(TutorServiceUnavailableException.class, failure -> {
                    assertThat(failure.getCause().getSuppressed()).hasSize(1);
                    assertThat(failure.getCause().getSuppressed()[0])
                            .isInstanceOf(HttpClientErrorException.Unauthorized.class);
                });
    }

    @Test
    void aQuotaRejectionWithoutRetryAfterCarriesNoResetInformation() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(aResponse().withStatus(429)));

        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOfSatisfying(TutorUsageLimitReachedException.class,
                        failure -> assertThat(failure.retryAfter()).isNull());
    }

    @Test
    void rejectsABlankAttemptIdBeforeTheTutorCall() {
        token("token-1");
        TutorMessageCommand command = new TutorMessageCommand(" ", "c937b369-6e98-4433-94be-c3bc40908841",
                "0d4680bb-8249-4c33-b468-307b55bd0031", "b5d151f1-9f08-45fd-b067-3bb163021b10",
                ChallengeType.BUG_HUNTING, TutorRiskLevel.HIGH, "How should I start?", null, null);

        assertThatThrownBy(() -> client.sendMessage(command))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("attemptId is required by the LLM contract");

        wireMock.verify(0, postRequestedFor(urlEqualTo(INTERACTIONS_URL)));
    }

    @Test
    void rejectsAnAttemptIdThatIsNotAUuid() {
        token("token-1");
        TutorMessageCommand command = new TutorMessageCommand("not-a-uuid", "c937b369-6e98-4433-94be-c3bc40908841",
                "0d4680bb-8249-4c33-b468-307b55bd0031", "b5d151f1-9f08-45fd-b067-3bb163021b10",
                ChallengeType.BUG_HUNTING, TutorRiskLevel.HIGH, "How should I start?", null, null);

        assertThatThrownBy(() -> client.sendMessage(command))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("attemptId must be a UUID");
    }

    @Test
    void aFailedInteractionNeverLeaksTheExpectedSolutionInItsError() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(aResponse().withStatus(503)));

        TutorMessageCommand base = command(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.MEDIUM);
        TutorMessageCommand withSolution = new TutorMessageCommand(base.attemptId(), base.challengeId(),
                base.courseCohortId(), base.learnerId(), base.modality(), base.riskLevel(), base.content(),
                base.conversationId(), "SECRET-SOLUTION");

        assertThatThrownBy(() -> client.sendMessage(withSolution))
                .isInstanceOf(TutorResultUncertainException.class)
                .satisfies(failure -> assertThat(throwableChainText(failure)).doesNotContain("SECRET-SOLUTION"));
    }

    @Test
    void opensAConversationThroughTheGatewayAndReturnsTheWelcome() {
        token("token-1");
        UUID key = UUID.randomUUID();
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .withHeader("Idempotency-Key", equalTo(key.toString()))
                .withHeader("Accept-Language", equalTo("pt"))
                .withHeader("X-Principal-Type", absent())
                .withRequestBody(matchingJsonPath("$.course_cohort_id", equalTo("0d4680bb-8249-4c33-b468-307b55bd0031")))
                .withRequestBody(matchingJsonPath("$.learner_id", equalTo("b5d151f1-9f08-45fd-b067-3bb163021b10")))
                .withRequestBody(matchingJsonPath("$.challenge_id", equalTo("c937b369-6e98-4433-94be-c3bc40908841")))
                .withRequestBody(matchingJsonPath("$.titulo", equalTo("Inheritance in Java")))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json").withBody("""
                        {"id":"349f7278-563e-45e6-8013-60158b129a65","estado":"ABIERTA",
                         "created_at":"2026-10-27T21:53:13.509538024Z",
                         "welcome_message":"Hello!\\n- material.pdf"}
                        """)));

        TutorConversation conversation = client.createConversation(conversationCommand("pt"), key);

        assertThat(conversation).isEqualTo(new TutorConversation(CONVERSATION_ID, "Hello!\n- material.pdf"));
        wireMock.verify(0, postRequestedFor(urlEqualTo(INTERACTIONS_PATH)));
    }

    @Test
    void sendsTheCourseSectionOnAnInteractionAndOmitsItWhenTheAttemptHasNone() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Start with a small example.","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                """)));

        client.sendMessage(firstCommand().withCourseSectionId("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102"));
        client.sendMessage(firstCommand());

        wireMock.verify(1, postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.course_section_id", equalTo("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102"))));
        wireMock.verify(1, postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.course_section_id", absent())));
    }

    @Test
    void aRetryOfTheSameInteractionKeySendsTheSameCourseSection() {
        token("token-1");
        UUID key = UUID.randomUUID();
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson("""
                {"message":"Start with a small example.","state":"completed",
                 "conversacion_id":"349f7278-563e-45e6-8013-60158b129a65"}
                """)));
        TutorMessageCommand scoped = firstCommand().withCourseSectionId("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102");

        client.sendMessage(scoped, key);
        client.sendMessage(scoped, key);

        wireMock.verify(2, postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withHeader("Idempotency-Key", equalTo(key.toString()))
                .withRequestBody(matchingJsonPath("$.course_section_id", equalTo("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102"))));
    }

    @Test
    void rejectsACourseSectionThatIsNotAUuidBeforeTheNetwork() {
        assertThatThrownBy(() -> client.sendMessage(firstCommand().withCourseSectionId("unit-1")))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("courseSectionId must be a UUID");

        assertThat(wireMock.getAllServeEvents()).isEmpty();
    }

    @Test
    void sendsTheCourseSectionWhenOpeningAConversationAndOmitsItOtherwise() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL)).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"349f7278-563e-45e6-8013-60158b129a65\"}")));
        TutorConversationCommand base = conversationCommand("es");

        client.createConversation(new TutorConversationCommand(base.attemptId(), base.challengeId(),
                base.courseCohortId(), base.learnerId(), base.title(), base.acceptLanguage(), "9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102"),
                UUID.randomUUID());
        client.createConversation(base, UUID.randomUUID());

        wireMock.verify(1, postRequestedFor(urlEqualTo(CONVERSATIONS_URL))
                .withRequestBody(matchingJsonPath("$.course_section_id", equalTo("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102"))));
        wireMock.verify(1, postRequestedFor(urlEqualTo(CONVERSATIONS_URL))
                .withRequestBody(matchingJsonPath("$.course_section_id", absent())));
    }

    @Test
    void aConversationWithoutWelcomeIsValidAndNoLanguageHeaderIsSentWhenBlank() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL))
                .withHeader("Accept-Language", absent())
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"349f7278-563e-45e6-8013-60158b129a65\"}")));

        assertThat(client.createConversation(conversationCommand(" "), null))
                .isEqualTo(new TutorConversation(CONVERSATION_ID, null));
        wireMock.verify(1, postRequestedFor(urlEqualTo(CONVERSATIONS_URL))
                .withHeader("Idempotency-Key", matching("[0-9a-f-]{36}")));
    }

    @Test
    void aBlankWelcomeIsTreatedAsMissing() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL)).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"349f7278-563e-45e6-8013-60158b129a65\",\"welcome_message\":\"  \"}")));

        assertThat(client.createConversation(conversationCommand("es"), UUID.randomUUID()).welcomeMessage()).isNull();
    }

    @Test
    void retriesUnauthorizedWithTheSameTokenWhenOpeningAConversation() {
        token("expired");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL))
                .inScenario("conversation-retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL))
                .inScenario("conversation-retry")
                .whenScenarioStateIs("retry")
                .withHeader("Authorization", equalTo("Bearer expired"))
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"349f7278-563e-45e6-8013-60158b129a65\"}")));
        UUID key = UUID.randomUUID();

        assertThat(client.createConversation(conversationCommand("es"), key).id()).isEqualTo(CONVERSATION_ID);

        wireMock.verify(2, postRequestedFor(urlEqualTo(CONVERSATIONS_URL))
                .withHeader("Idempotency-Key", equalTo(key.toString())));
    }

    @Test
    void aSecondUnauthorizedWhenOpeningAConversationKeepsTheFirstAsSuppressed() {
        token("expired");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL)).willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> client.createConversation(conversationCommand("es"), UUID.randomUUID()))
                .isInstanceOfSatisfying(TutorServiceUnavailableException.class,
                        failure -> assertThat(failure.getCause().getSuppressed()).hasSize(1));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 403, 422, 500, 503})
    void mapsUpstreamFailuresWhenOpeningAConversationToTheStableDomainError(int status) {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"status\":" + status + "}")));

        assertThatThrownBy(() -> client.createConversation(conversationCommand("es"), UUID.randomUUID()))
                .isInstanceOf(TutorServiceUnavailableException.class)
                .hasMessage("The LLM tutor conversation could not be opened");
    }

    @Test
    void aConnectionFailureWhenOpeningAConversationIsReportedAsUnavailable() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> client.createConversation(conversationCommand("es"), UUID.randomUUID()))
                .isInstanceOf(TutorServiceUnavailableException.class);
    }

    @Test
    void rejectsAConversationResponseWithoutAnId() {
        token("token-1");
        wireMock.stubFor(post(urlEqualTo(CONVERSATIONS_URL)).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{\"welcome_message\":\"Hi\"}")));

        assertThatThrownBy(() -> client.createConversation(conversationCommand("es"), UUID.randomUUID()))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("The LLM tutor returned an invalid conversation");
    }

    @Test
    void rejectsOpeningAConversationWithoutAConsistentPersistedOrganizationBeforeAnyNetworkCall() {
        when(organizations.ofAttemptInChallenge(ATTEMPT_ID, CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> client.createConversation(conversationCommand("es"), UUID.randomUUID()))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("The attempt has no consistent persisted organization");

        wireMock.verify(0, postRequestedFor(urlEqualTo(CONVERSATIONS_URL)));
    }

    @Test
    void rejectsAnIncompleteConversationCommandBeforeAnyNetworkCall() {
        assertThatThrownBy(() -> client.createConversation(new TutorConversationCommand(ATTEMPT_ID,
                "c937b369-6e98-4433-94be-c3bc40908841", "0d4680bb-8249-4c33-b468-307b55bd0031",
                "b5d151f1-9f08-45fd-b067-3bb163021b10", " ", "es"), UUID.randomUUID()))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("title is required by the LLM contract");
        assertThatThrownBy(() -> client.createConversation(new TutorConversationCommand(ATTEMPT_ID,
                "c937b369-6e98-4433-94be-c3bc40908841", "0d4680bb-8249-4c33-b468-307b55bd0031",
                null, "Title", "es"), UUID.randomUUID()))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessage("learnerId is required by the LLM contract");

        wireMock.verify(0, postRequestedFor(urlEqualTo(CONVERSATIONS_URL)));
    }

    private TutorConversationCommand conversationCommand(String language) {
        return new TutorConversationCommand(ATTEMPT_ID, "c937b369-6e98-4433-94be-c3bc40908841",
                "0d4680bb-8249-4c33-b468-307b55bd0031", "b5d151f1-9f08-45fd-b067-3bb163021b10",
                "Inheritance in Java", language);
    }

    private static String throwableChainText(Throwable failure) {
        StringBuilder text = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            text.append(current.getMessage()).append('\n');
            for (Throwable suppressed : current.getSuppressed()) {
                text.append(suppressed.getMessage()).append('\n');
            }
        }
        return text.toString();
    }

    private void token(String value) {
        serviceToken.set(value);
    }

    @Test
    void sendsThePersistedOrganizationAndRejectsMissingOrInconsistentOwnershipBeforeTheNetwork() {
        wireMock.resetAll();
        when(organizations.ofAttemptInChallenge(ATTEMPT_ID, CHALLENGE_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> client.sendMessage(firstCommand()))
                .isInstanceOf(TutorProviderContractException.class);

        assertThat(wireMock.getAllServeEvents()).isEmpty();
    }

    private TutorMessageCommand firstCommand() {
        return command(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.MEDIUM);
    }

    private TutorMessageCommand command(ChallengeType modality, TutorRiskLevel riskLevel) {
        return new TutorMessageCommand(
                "8be1f600-32c8-4526-8a9f-8f16982bc33c",
                "c937b369-6e98-4433-94be-c3bc40908841",
                "0d4680bb-8249-4c33-b468-307b55bd0031",
                "b5d151f1-9f08-45fd-b067-3bb163021b10",
                modality, riskLevel,
                "How should I start?",
                null, null);
    }
}
