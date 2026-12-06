package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptMessageEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Task #6400: authorized desktop route through the HTTP adapter and stores. */
@SpringBootTest(properties = {"app.assessment.mock.enabled=true", "app.assessment.pairing-pepper-ref=inline:test",
        "app.tutor.client=http", "app.client-id=practical-challenge-service", "app.client-secret=flow-test-secret",
        "eureka.client.enabled=false", "spring.datasource.url=jdbc:h2:mem:tutor-http-flow;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class AssessmentTutorHttpFlowIntegrationTest {
    private static final String UPSTREAM = "/api/llm/tutor/interactions";
    private static final String CONVERSATIONS = "/api/llm/tutor/conversations";
    private static final String MATERIALS = "/api/llm/tutor/materials";
    private static final String CONVERSATION = "c7d2e3f4-1234-5678-9abc-def012345678";
    private static final String STUDENT = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();
    @Autowired private MockMvc mvc;
    @Autowired private ApplicationContext context;
    @Autowired private ObjectMapper mapper;
    @Autowired private PairingCodeService codes;
    @Autowired private ConsentCatalog consent;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private AttemptFreezeService freeze;
    @Autowired private TutorTranscriptRepository transcripts;
    @Autowired private TutorInteractionRepository interactions;
    @Autowired private StubEngineChallengeJpaRepository engineChallenges;
    @MockitoBean private PracticalChallengeCatalog catalog;
    private AttemptEntity attempt;
    private SessionTestClient.Paired session;

    @DynamicPropertySource
    static void gatewayLocation(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", gateway::baseUrl);
    }

    @BeforeEach
    void pairAndConfigureHttpContract() throws Exception {
        attempt = new AttemptFixture(context).createAttempt(STUDENT);
        session = new SessionTestClient(mvc, codes, consent, Instant::now).pair(attempt);
        when(catalog.typeOf(any())).thenReturn(ChallengeType.BUG_HUNTING);
        reply("Start with a small example", CONVERSATION);
    }

    @ParameterizedTest
    @CsvSource({"guardrail_output,codigo_reemplazado", "rules,provider_unavailable"})
    void firstMessageUsesTrustedIdentityAndReturnsOneCompleteJsonResponse(String origin, String reason) throws Exception {
        gateway.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(UPSTREAM))
                .willReturn(okJson("""
                        {"message":"Start with a small example","state":"completed",
                         "conversacion_id":"%s","origin":"%s",
                         "incident_reason":"%s"}
                        """.formatted(CONVERSATION, origin, reason))));
        UUID requestId = UUID.randomUUID();
        String body = """
                {"content":"Help me reason","client_request_id":"%s",
                 "attempt_id":"forged","learner_id":"forged","risk_level":"low",
                 "student_context":{"files":[{"path":"private.txt","content":"Do not forward"}]}}
                """.formatted(requestId);
        String response = send(body).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("Start with a small example"))
                .andExpect(jsonPath("$.state").value("completed"))
                .andExpect(jsonPath("$.conversation_id").value(CONVERSATION))
                .andReturn().getResponse().getContentAsString();
        assertThat(keys(mapper.readTree(response))).containsExactlyInAnyOrder("message", "state", "conversation_id");
        LoggedRequest outbound = calls().getFirst();
        JsonNode payload = mapper.readTree(outbound.getBodyAsString());
        assertThat(keys(payload)).containsExactlyInAnyOrder("attempt_id", "challenge_id", "course_cohort_id",
                "learner_id", "message", "risk_level", "assistance", "hint_step", "challenge_context");
        assertThat(payload.path("attempt_id").asText()).isEqualTo(attempt.getId());
        assertThat(payload.path("challenge_id").asText()).isEqualTo(attempt.getPracticalChallenge().getId());
        assertThat(payload.path("course_cohort_id").asText()).isEqualTo(attempt.getCourseCohortId());
        assertThat(payload.path("learner_id").asText()).isEqualTo(STUDENT);
        assertThat(payload.path("risk_level").asText()).isEqualTo("high");
        assertThat(payload.path("message").asText()).isEqualTo("Help me reason");
        assertThat(outbound.getHeader("Authorization")).isEqualTo("Bearer test-service-token");
        assertThat(outbound.getHeader("Idempotency-Key")).isEqualTo(stableKey(requestId).toString());
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getLlmConversationId()).isEqualTo(CONVERSATION);
        gateway.verify(1, postRequestedFor(urlPathEqualTo(UPSTREAM)));
    }

    @Test
    void subsequentMessageReusesConversationAndReplayDoesNotDuplicateTurnsOrHttpCalls() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        send(question(first, "First question")).andExpect(status().isOk());
        reply("Consider the invariant", CONVERSATION);
        String secondBody = question(second, "Second question");
        String result = send(secondBody).andExpect(status().isOk()).andExpect(jsonPath("$.message")
                .value("Consider the invariant")).andReturn().getResponse().getContentAsString();
        send(secondBody).andExpect(status().isOk()).andExpect(content().json(result));
        gateway.verify(2, postRequestedFor(urlPathEqualTo(UPSTREAM)));
        var secondCall = calls().stream().filter(call -> stableKey(second).toString()
                .equals(call.getHeader("Idempotency-Key"))).findFirst().orElseThrow();
        JsonNode payload = mapper.readTree(secondCall.getBodyAsString());
        assertThat(payload.path("conversacion_id").asText()).isEqualTo(CONVERSATION);
        assertThat(keys(payload)).containsExactlyInAnyOrder("attempt_id", "challenge_id", "course_cohort_id",
                "learner_id", "message", "risk_level", "conversacion_id", "assistance", "hint_step",
                "challenge_context");
        assertThat(payload.path("message").asText()).isEqualTo("Second question");
        assertThat(transcript()).extracting(TutorTranscriptMessageEntity::getContent)
                .containsExactly("First question", "Start with a small example", "Second question", "Consider the invariant");
        assertThat(transcript()).extracting(TutorTranscriptMessageEntity::getPosition).containsExactly(0L, 1L, 2L, 3L);
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).hasSize(2);
    }

    @Test
    void submittedAttemptRejectsNewQuestionsAndReplayWithoutChangingItsConversation() throws Exception {
        String original = question(UUID.randomUUID(), "Before submission");
        send(original).andExpect(status().isOk());
        freeze.freeze(attempt.getId(), "a".repeat(40));
        send(question(UUID.randomUUID(), "After submission")).andExpect(status().isConflict());
        send(original).andExpect(status().isConflict());
        gateway.verify(1, postRequestedFor(urlPathEqualTo(UPSTREAM)));
        var closed = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(closed.getLlmConversationId()).isEqualTo(CONVERSATION);
        assertThat(transcript()).extracting(TutorTranscriptMessageEntity::getContent)
                .containsExactly("Before submission", "Start with a small example");
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).hasSize(1);
    }

    @Test
    void foreignProviderConversationCannotReplaceTheAttemptConversationAndFailureReplaysLocally() throws Exception {
        send(question(UUID.randomUUID(), "First question")).andExpect(status().isOk());
        reply("Foreign reply", UUID.randomUUID().toString());
        UUID failedRequest = UUID.randomUUID();
        String body = question(failedRequest, "Second question");
        send(body).andExpect(status().isBadGateway());
        send(body).andExpect(status().isBadGateway());
        gateway.verify(2, postRequestedFor(urlPathEqualTo(UPSTREAM)));
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getLlmConversationId()).isEqualTo(CONVERSATION);
        assertThat(interactions.findById(stableKey(failedRequest)).orElseThrow().getOutcome())
                .isEqualTo(TutorInteractionOutcome.INVALID_RESPONSE);
        assertThat(transcript()).extracting(TutorTranscriptMessageEntity::getContent)
                .containsExactly("First question", "Start with a small example");
    }

    @Test
    void pendingRemoteResultRecoversWithTheSameKeyAndNeverCreatesAnotherTurn() throws Exception {
        gateway.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(UPSTREAM))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(409)));
        UUID originalId = UUID.randomUUID();
        String body = question(originalId, "Recover this question");
        send(body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/tutor-result-uncertain"));
        send(question(UUID.randomUUID(), "Different question")).andExpect(status().isConflict());
        reply("Recovered answer", CONVERSATION);
        send(body).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Recovered answer"));
        send(body).andExpect(status().isOk());
        gateway.verify(2, postRequestedFor(urlPathEqualTo(UPSTREAM))
                .withHeader("Idempotency-Key", equalTo(stableKey(originalId).toString())));
        assertThat(transcript()).hasSize(2);
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).hasSize(1);
    }

    @Test
    void anotherSessionPathIsRejectedBeforeHttpDispatch() throws Exception {
        mvc.perform(post(path(UUID.randomUUID().toString())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", attempt.getId())
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                .content(question(UUID.randomUUID(), "Question"))).andExpect(status().isForbidden());
        gateway.verify(0, postRequestedFor(urlPathEqualTo(UPSTREAM)));
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).isEmpty();
    }

    @Test
    void openingTheChatGreetsOnceAndTheFirstQuestionContinuesThatConversation() throws Exception {
        givenEngineTitle();
        stubConversation(201, "{\"id\":\"" + CONVERSATION + "\",\"welcome_message\":\"Hi!\\n- material.pdf\"}");

        open("pt-BR").andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation_id").value(CONVERSATION))
                .andExpect(jsonPath("$.welcome_message").value("Hi!\n- material.pdf"));

        LoggedRequest opening = conversationCalls().getFirst();
        JsonNode payload = mapper.readTree(opening.getBodyAsString());
        assertThat(keys(payload)).containsExactlyInAnyOrder("course_cohort_id", "learner_id", "challenge_id", "titulo");
        assertThat(payload.path("titulo").asText()).isEqualTo("Inheritance in Java");
        assertThat(payload.path("learner_id").asText()).isEqualTo(STUDENT);
        assertThat(opening.getUrl()).isEqualTo(CONVERSATIONS + "?organization_id=" + attempt.getOrganizationId());
        assertThat(opening.getHeader("Accept-Language")).isEqualTo("pt");
        assertThat(opening.getHeader("Authorization")).isEqualTo("Bearer test-service-token");
        assertThat(opening.getHeader("Idempotency-Key")).isNotBlank();
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getLlmConversationId()).isEqualTo(CONVERSATION);

        send(question(UUID.randomUUID(), "First question")).andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation_id").value(CONVERSATION));
        assertThat(mapper.readTree(calls().getFirst().getBodyAsString()).path("conversacion_id").asText())
                .isEqualTo(CONVERSATION);
        gateway.verify(1, postRequestedFor(urlPathEqualTo(CONVERSATIONS)));
    }

    @Test
    void reopeningTheChatReturnsTheStoredConversationWithoutAnotherProviderCall() throws Exception {
        givenEngineTitle();
        stubConversation(201, "{\"id\":\"" + CONVERSATION + "\",\"welcome_message\":\"Hi!\"}");
        open(null).andExpect(status().isOk());

        String again = open(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation_id").value(CONVERSATION)).andReturn().getResponse()
                .getContentAsString();

        assertThat(keys(mapper.readTree(again))).containsExactly("conversation_id");
        gateway.verify(1, postRequestedFor(urlPathEqualTo(CONVERSATIONS)));
    }

    @Test
    void aTutorWithoutWelcomeStillReturnsTheConversation() throws Exception {
        givenEngineTitle();
        stubConversation(201, "{\"id\":\"" + CONVERSATION + "\"}");

        String body = open("en").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(keys(mapper.readTree(body))).containsExactly("conversation_id");
    }

    @Test
    void aProviderFailureLeavesTheChatWorkingAndTheFirstQuestionCreatesTheConversation() throws Exception {
        givenEngineTitle();
        stubConversation(503, "{}");

        String body = open("es").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(mapper.readTree(body).isEmpty()).isTrue();
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getLlmConversationId()).isNull();
        send(question(UUID.randomUUID(), "First question")).andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation_id").value(CONVERSATION));
        assertThat(mapper.readTree(calls().getFirst().getBodyAsString()).has("conversacion_id")).isFalse();
    }

    @Test
    void listsTheMaterialOfTheAttemptBoundToTheToken() throws Exception {
        gateway.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathEqualTo(MATERIALS))
                .willReturn(okJson("{\"items\":[{\"id\":\"doc-1\",\"name\":\"Unit 1 slides\"},"
                        + "{\"id\":\"doc-2\",\"name\":\"Lab guide\"}]}")));

        materials(session.sessionId(), "assessment.ai").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value("doc-1"))
                .andExpect(jsonPath("$.items[0].name").value("Unit 1 slides"));

        gateway.verify(1, getRequestedFor(urlPathEqualTo(MATERIALS))
                .withQueryParam("course_cohort_id", equalTo(attempt.getCourseCohortId()))
                .withQueryParam("learner_id", equalTo(STUDENT)));
    }

    @Test
    void theMaterialRouteNeedsTheAiScope() throws Exception {
        materials(session.sessionId(), "assessment.ingest,assessment.git").andExpect(status().isForbidden());

        gateway.verify(0, getRequestedFor(urlPathEqualTo(MATERIALS)));
    }

    @Test
    void aProviderFailureOnTheMaterialListIsAControlledError() throws Exception {
        gateway.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathEqualTo(MATERIALS))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(503)));

        materials(session.sessionId(), "assessment.ai").andExpect(status().isServiceUnavailable());
    }

    private ResultActions materials(String sessionId, String scopes) throws Exception {
        return mvc.perform(get("/api/practical-challenge/assessment/sessions/" + sessionId + "/ai/materials")
                .header("X-Principal-Type", "assessment").header("X-Attempt-Id", attempt.getId())
                .header("X-Assessment-Scopes", scopes).header("X-Assessment-Contract", "1.0"));
    }

    private ResultActions open(String language) throws Exception {
        var request = post("/api/practical-challenge/assessment/sessions/" + session.sessionId() + "/ai/conversation")
                .header("X-Principal-Type", "assessment").header("X-Attempt-Id", attempt.getId())
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0");
        return mvc.perform(language == null ? request : request.header("Accept-Language", language));
    }

    private void givenEngineTitle() {
        engineChallenges.save(StubEngineChallengeEntity.builder().id(attempt.getPracticalChallenge().getId())
                .title("Inheritance in Java").difficulty(Difficulty.BASIC).build());
    }

    private void stubConversation(int status, String body) {
        gateway.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(CONVERSATIONS))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(status)
                        .withHeader("Content-Type", "application/json").withBody(body)));
    }

    private List<LoggedRequest> conversationCalls() {
        return gateway.findAll(postRequestedFor(urlPathEqualTo(CONVERSATIONS)));
    }

    private ResultActions send(String body) throws Exception {
        return mvc.perform(post(path(session.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", attempt.getId())
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String question(UUID requestId, String text) throws Exception {
        return mapper.writeValueAsString(java.util.Map.of("content", text, "client_request_id", requestId));
    }

    private String path(String sessionId) {
        return "/api/practical-challenge/assessment/sessions/" + sessionId + "/ai/messages";
    }

    private UUID stableKey(UUID requestId) {
        return UUID.nameUUIDFromBytes((session.sessionId() + ":" + requestId).getBytes(StandardCharsets.UTF_8));
    }

    private void reply(String message, String conversation) {
        gateway.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo(UPSTREAM))
                .withHeader("Authorization", equalTo("Bearer test-service-token"))
                .willReturn(okJson("{\"message\":\"" + message + "\",\"state\":\"completed\","
                        + "\"conversacion_id\":\"" + conversation + "\"}")));
    }

    private List<LoggedRequest> calls() {
        return gateway.findAll(postRequestedFor(urlPathEqualTo(UPSTREAM)));
    }

    private List<TutorTranscriptMessageEntity> transcript() {
        return transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId());
    }

    private Set<String> keys(JsonNode value) {
        Set<String> keys = new HashSet<>();
        value.fieldNames().forEachRemaining(keys::add);
        return keys;
    }
}
