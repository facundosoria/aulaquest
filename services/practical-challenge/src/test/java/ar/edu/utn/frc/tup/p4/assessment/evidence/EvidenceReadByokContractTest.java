package ar.edu.utn.frc.tup.p4.assessment.evidence;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEventPayloadService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEvidenceSummaryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentTimelineQueryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptTelemetryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TelemetryAdmission;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceReadController;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistancePolicy;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantEvidence;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantService;
import ar.edu.utn.frc.tup.p4.assistant.application.ContextSanitizer;
import ar.edu.utn.frc.tup.p4.assistant.application.OpenAiRequestParser;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantLlmClient;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorAiEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorEvidenceQueryService;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorReferenceSolutionResolver;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Contract of the evidence the teacher reads (AC-33, AC-50, AC-74): what an assistant step writes, synchronous and
 * streamed, with and without metadata, and what the read endpoint returns for it. The stored payload keeps its
 * camelCase members; the read adds the snake_case ones. A skipped key never carries the key nor its mask.
 */
class EvidenceReadByokContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID SESSION = UUID.fromString("6b0d6f0e-0000-4000-8000-000000000010");
    private static final UUID ORGANIZATION = UUID.fromString("0a0a0a0a-0000-4000-8000-000000000001");
    private static final String ATTEMPT = "3f2c1d7e-0000-4000-8000-000000000001";
    private static final String STUDENT = "d01739f8-0000-4000-8000-000000000003";
    private static final UUID EVENT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String SECRET = "sk-secret-value-123456";
    private static final String MASK = "sk-...3456";

    private final List<ObjectNode> payloads = new ArrayList<>();
    private final List<String> types = new ArrayList<>();
    private final FakeLlm llm = new FakeLlm();
    private final AssessmentEventPayloadService payloadService = mock(AssessmentEventPayloadService.class);
    private final EvidenceAccessPolicy accessPolicy = mock(EvidenceAccessPolicy.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AssessmentProperties assessmentProperties = mock(AssessmentProperties.class);
    private AssistantService service;
    private EvidenceReadController controller;

    private void wire(String aiPolicy, boolean allowSocratic) {
        TutorAiEventSink sink = new TutorAiEventSink() {
            @Override
            public void append(UUID sessionId, String type, ObjectNode payload) {
                append(sessionId, type, 1, payload);
            }

            @Override
            public void append(UUID sessionId, String type, int typeVersion, ObjectNode payload) {
                types.add(type);
                payloads.add(payload);
            }
        };
        AssistantProperties props = new AssistantProperties(allowSocratic, true, "tpi-assistant", 524288, 200, 60000,
                200000, List.of("read_file"), List.of("read_file"), 60000, Duration.ofMinutes(5), 5, null, null,
                20000);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .challengeType(ChallengeTypeEntity.builder().id("type-1").build()).statement("s").build();
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).practicalChallenge(challenge).studentId(STUDENT)
                .courseCohortId("b1b54a05-0000-4000-8000-000000000004").llmAllowed(true).aiPolicy(aiPolicy)
                .attemptMode("PRACTICE").build();
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        PersistedOrganizationLookup lookup = mock(PersistedOrganizationLookup.class);
        when(lookup.ofAttempt(ATTEMPT)).thenReturn(Optional.of(ORGANIZATION));
        TutorReferenceSolutionResolver references = mock(TutorReferenceSolutionResolver.class);
        when(references.resolve(any())).thenAnswer(call -> call.getArgument(0));
        AssistantStepStore store = mock(AssistantStepStore.class);
        when(store.reserve(any(), anyString())).thenReturn(true);
        AssistancePolicy policies = new AssistancePolicy(props, JSON);
        service = new AssistantService(attempts, mock(OrganizationAccess.class), lookup, store,
                new OpenAiRequestParser(JSON), policies, new ContextSanitizer(props, policies), llm,
                new TutorAiEvidenceRecorder(sink), new AssistantEvidence(sink), references, props,
                Clock.fixed(Instant.parse("2026-11-12T12:00:00Z"), ZoneOffset.UTC));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        controller = new EvidenceReadController(mock(AssessmentEvidenceSummaryService.class),
                mock(AssessmentTimelineQueryService.class), payloadService, accessPolicy,
                mock(EvidenceAccessAuditService.class), mock(AttemptEnvironmentModePort.class), assessmentProperties,
                attempts, mock(ClientIpResolver.class), mock(TutorEvidenceQueryService.class),
                mock(AttemptTelemetryService.class), mock(TelemetryAdmission.class));
    }

    private SessionPrincipal principal() {
        return new SessionPrincipal(SESSION, ATTEMPT, STUDENT, "key", "pk", Set.of(SessionScope.AI));
    }

    private static String body(boolean stream) {
        return "{\"model\":\"tpi-assistant\",\"stream\":" + stream + ",\"messages\":[{\"role\":\"user\","
                + "\"content\":\"how do I iterate a map?\"}],\"tools\":[]}";
    }

    private ObjectNode stored(String type) {
        return payloads.get(types.indexOf(type));
    }

    // What the teacher gets when the endpoint reads the event the step stored.
    private JsonNode read(ObjectNode payload) {
        when(payloadService.payload(UUID.fromString(ATTEMPT), EVENT)).thenReturn(payload);
        Authentication authentication = mock(Authentication.class);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))).when(authentication).getAuthorities();
        return controller.payload(ATTEMPT, EVENT, "prof-1", authentication, mock(HttpServletRequest.class))
                .getBody();
    }

    private static AssistantStepResult answered(String scope, List<AssistantStepResult.SkippedKey> skipped,
            String classifier) {
        return new AssistantStepResult("step_1", "Use entrySet().", List.of(), List.of(), "asks_how_to", "stop", 812,
                96, 512, 40, null, "openai", "gpt-4o-mini", scope, skipped, classifier);
    }

    @Test
    void aSynchronousStepExposesCredentialScopeSkippedKeysAndClassifierStatusInSnakeCase() {
        wire("ASSISTED", false);
        llm.result = answered("COURSE", List.of(new AssistantStepResult.SkippedKey("gemini", "provider_not_admitted"),
                new AssistantStepResult.SkippedKey("anthropic", "quota_cooldown")), "UNAVAILABLE");

        service.complete(principal(), UUID.randomUUID(), UUID.randomUUID(), body(false));

        JsonNode wire = read(stored("AI_RESPONSE"));
        assertThat(wire.get("credential_scope").asString()).isEqualTo("COURSE");
        assertThat(wire.get("credentialScope").asString()).isEqualTo("COURSE");
        assertThat(wire.get("skipped_keys")).hasSize(2);
        assertThat(wire.get("skipped_keys").get(0).get("provider").asString()).isEqualTo("gemini");
        assertThat(wire.get("skipped_keys").get(0).get("reason").asString()).isEqualTo("provider_not_admitted");
        assertThat(wire.get("classifier_status").asString()).isEqualTo("UNAVAILABLE");
        assertThat(wire.get("provider").asString()).isEqualTo("openai");
        assertThat(wire.get("promptTokens").asLong()).isEqualTo(812);
    }

    @Test
    void aStreamedStepExposesTheSameMembersFromTheUsageEvent() {
        wire("ASSISTED", false);
        ObjectNode usage = JSON.createObjectNode().put("prompt_tokens", 100).put("completion_tokens", 20)
                .put("provider", "openai").put("model", "gpt-4o-mini").put("credential_scope", "STUDENT")
                .put("classifier_status", "UNREADABLE");
        usage.putArray("skipped_keys").addObject().put("provider", "gemini").put("reason", "suspended");
        llm.events = List.of(new AssistantLlmClient.StreamEvent("text_delta", JSON.createObjectNode()
                .put("text", "ok")), new AssistantLlmClient.StreamEvent("usage", usage),
                new AssistantLlmClient.StreamEvent("end", JSON.createObjectNode().put("finish_reason", "stop")));
        AssistantService.Prepared prepared = service.prepare(principal(), UUID.randomUUID(), UUID.randomUUID(),
                body(true), true);

        service.stream(prepared, (event, data) -> { });

        JsonNode wire = read(stored("AI_RESPONSE"));
        assertThat(wire.get("credential_scope").asString()).isEqualTo("STUDENT");
        assertThat(wire.get("skipped_keys").get(0).get("provider").asString()).isEqualTo("gemini");
        assertThat(wire.get("skipped_keys").get(0).get("reason").asString()).isEqualTo("suspended");
        assertThat(wire.get("classifier_status").asString()).isEqualTo("UNREADABLE");
    }

    @Test
    void aStepWithoutMetadataReadsLikeBeforeAndAddsNothing() {
        wire("ASSISTED", false);
        llm.result = new AssistantStepResult("step_1", "Hi", List.of(), List.of(), "other", "stop", new AssistantStepResult.Usage(10, 5, 1));

        service.complete(principal(), UUID.randomUUID(), UUID.randomUUID(), body(false));

        JsonNode wire = read(stored("AI_RESPONSE"));
        assertThat(wire.has("credential_scope")).isFalse();
        assertThat(wire.has("credentialScope")).isFalse();
        assertThat(wire.has("skipped_keys")).isFalse();
        assertThat(wire.has("skippedKeys")).isFalse();
        assertThat(wire.has("classifier_status")).isFalse();
        assertThat(wire.get("promptTokens").asLong()).isEqualTo(10);
    }

    @Test
    void aStreamWithoutMetadataAddsNothingEither() {
        wire("ASSISTED", false);
        llm.events = List.of(new AssistantLlmClient.StreamEvent("usage", JSON.createObjectNode()
                .put("prompt_tokens", 3).put("completion_tokens", 2)),
                new AssistantLlmClient.StreamEvent("end", JSON.createObjectNode().put("finish_reason", "stop")));
        AssistantService.Prepared prepared = service.prepare(principal(), UUID.randomUUID(), UUID.randomUUID(),
                body(true), true);

        service.stream(prepared, (event, data) -> { });

        JsonNode wire = read(stored("AI_RESPONSE"));
        assertThat(wire.has("credential_scope")).isFalse();
        assertThat(wire.has("skipped_keys")).isFalse();
        assertThat(wire.get("promptTokens").asLong()).isEqualTo(3);
    }

    @Test
    void aSkippedKeyNeverCarriesTheKeyNorItsMask() {
        wire("ASSISTED", false);
        ObjectNode usage = JSON.createObjectNode().put("prompt_tokens", 1).put("completion_tokens", 1);
        usage.putArray("skipped_keys").addObject().put("provider", "gemini").put("reason", "failing")
                .put("api_key", SECRET).put("masked_key", MASK).put("key", SECRET);
        llm.events = List.of(new AssistantLlmClient.StreamEvent("usage", usage),
                new AssistantLlmClient.StreamEvent("end", JSON.createObjectNode().put("finish_reason", "stop")));
        AssistantService.Prepared prepared = service.prepare(principal(), UUID.randomUUID(), UUID.randomUUID(),
                body(true), true);

        service.stream(prepared, (event, data) -> { });

        String storedText = stored("AI_RESPONSE").toString();
        String readText = read(stored("AI_RESPONSE")).toString();
        assertThat(storedText).doesNotContain(SECRET, MASK, "api_key", "masked_key");
        assertThat(readText).doesNotContain(SECRET, MASK, "api_key", "masked_key");
        assertThat(JSON.readTree(readText).get("skipped_keys").get(0).propertyNames())
                .containsExactlyInAnyOrder("provider", "reason");
    }

    @Test
    void theReadNeverReturnsMoreThanProviderAndReasonEvenForAnOldStoredShape() {
        wire("ASSISTED", false);
        ObjectNode legacy = JSON.createObjectNode();
        legacy.putArray("skippedKeys").addObject().put("provider", "gemini").put("reason", "failing")
                .put("masked", MASK);

        String readText = read(legacy).toString();

        assertThat(readText).contains("\"skipped_keys\":[{\"provider\":\"gemini\",\"reason\":\"failing\"}]");
        assertThat(JSON.readTree(readText).get("skipped_keys").get(0).has("masked")).isFalse();
    }

    @Test
    void aTokenCapBlockLeavesAnEventWithReasonUsedCapAndAssistance() {
        wire("AGENT", false);
        ObjectNode problem = JSON.createObjectNode().put("code", "LLM_ASSISTANT_TOKEN_CAP_REACHED")
                .put("used_tokens", 5200).put("cap_tokens", 5000).put("assistance", "AGENT");
        llm.failure = AssistantException.fromUpstream(409, problem);

        AssistantException failure = org.junit.jupiter.api.Assertions.assertThrows(AssistantException.class,
                () -> service.complete(principal(), UUID.randomUUID(), UUID.randomUUID(), body(false)));

        assertThat(failure.slug()).isEqualTo("ai-token-cap-reached");
        assertThat(types).contains("AI_POLICY_DENIED", "AI_REJECTED");
        JsonNode wire = read(stored("AI_POLICY_DENIED"));
        assertThat(wire.get("reason").asString()).isEqualTo("TOKEN_CAP");
        assertThat(wire.get("used_tokens").asLong()).isEqualTo(5200);
        assertThat(wire.get("cap_tokens").asLong()).isEqualTo(5000);
        assertThat(wire.get("assistance").asString()).isEqualTo("AGENT");
        assertThat(types).doesNotContain("AI_RESPONSE");
    }

    @Test
    void aStreamedTokenCapBlockIsRecordedToo() {
        wire("ASSISTED", false);
        llm.events = List.of(new AssistantLlmClient.StreamEvent("error", JSON.createObjectNode().put("status", 409)
                .put("code", "LLM_ASSISTANT_TOKEN_CAP_REACHED").put("used_tokens", 2100).put("cap_tokens", 2000)
                .put("assistance", "ASSISTED")));
        AssistantService.Prepared prepared = service.prepare(principal(), UUID.randomUUID(), UUID.randomUUID(),
                body(true), true);
        List<String> sent = new ArrayList<>();

        service.stream(prepared, (event, data) -> sent.add(event));

        assertThat(sent).containsExactly("error", "end");
        JsonNode wire = read(stored("AI_POLICY_DENIED"));
        assertThat(wire.get("reason").asString()).isEqualTo("TOKEN_CAP");
        assertThat(wire.get("used_tokens").asLong()).isEqualTo(2100);
    }

    @Test
    void aClassifierBlockOfTheSocraticTutorIsRecordedWithItsAssistanceAndStatus() {
        wire("SOCRATIC_TUTOR", true);
        llm.failure = AssistantException.fromUpstream(409, JSON.createObjectNode()
                .put("code", "LLM_ASSISTANT_CLASSIFIER_UNAVAILABLE"));

        org.junit.jupiter.api.Assertions.assertThrows(AssistantException.class,
                () -> service.complete(principal(), UUID.randomUUID(), UUID.randomUUID(), body(false)));

        JsonNode wire = read(stored("AI_POLICY_DENIED"));
        assertThat(wire.get("reason").asString()).isEqualTo("ASSISTANT_CLASSIFIER_UNAVAILABLE");
        assertThat(wire.get("assistance").asString()).isEqualTo("SOCRATIC_TUTOR");
        assertThat(wire.get("classifier_status").asString()).isEqualTo("UNAVAILABLE");
        assertThat(wire.has("used_tokens")).isFalse();
    }

    @Test
    void otherFailuresLeaveNoBlockEvent() {
        wire("ASSISTED", false);
        llm.failure = AssistantException.fromUpstream(409, JSON.createObjectNode()
                .put("code", "LLM_FUNCTION_DISABLED"));

        org.junit.jupiter.api.Assertions.assertThrows(AssistantException.class,
                () -> service.complete(principal(), UUID.randomUUID(), UUID.randomUUID(), body(false)));

        assertThat(types).doesNotContain("AI_POLICY_DENIED");
    }

    @Test
    void anErasureMarkerIsReturnedVerbatim() {
        wire("ASSISTED", false);
        ObjectNode marker = JSON.createObjectNode().put("erased", true);

        assertThat(read(marker)).isEqualTo(marker);
    }

    @Test
    void skippedKeysOfDropsEveryMemberButProviderAndReason() {
        JsonNode raw = JSON.readTree("[{\"provider\":\"gemini\",\"reason\":\"failing\",\"key\":\"" + SECRET
                + "\"},{\"reason\":\"no provider\"}]");

        List<AssistantStepResult.SkippedKey> keys = AssistantStepResult.skippedKeysOf(raw);

        assertThat(keys).containsExactly(new AssistantStepResult.SkippedKey("gemini", "failing"));
        assertThat(AssistantStepResult.skippedKeysOf(null)).isEmpty();
        assertThat(AssistantStepResult.skippedKeysOf(JSON.createObjectNode())).isEmpty();
    }

    /** Scriptable llm client. */
    private static final class FakeLlm implements AssistantLlmClient {
        private AssistantStepResult result;
        private RuntimeException failure;
        private List<StreamEvent> events = List.of();

        @Override
        public AssistantStepResult step(StepCall call) {
            if (failure != null) {
                throw failure;
            }
            return result;
        }

        @Override
        public void stream(StepCall call, Consumer<StreamEvent> consumer) {
            if (failure != null) {
                throw failure;
            }
            events.forEach(consumer);
        }

        @Override
        public void cancel(UUID organizationId, String stepId) {
            // Nothing to cancel in the scripted client.
        }
    }
}
