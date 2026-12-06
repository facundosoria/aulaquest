package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmFunction;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelStatus;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07ErrorTranslator;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07RestClientFactory;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.EvaluatorDeployLock;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.noContent;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.function.Executable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests of the real {@link T07LlmAdminClient} against a WireMock Gateway
 * (contract §2.3): the five operations read the JSON T07 really answers
 * ({@code DeploymentResponse} in snake_case, listed in a {@code {items}}
 * page), the deploy sends its {@code CreateDeployment} and upstream errors
 * map to {@link LlmModelException} (audit BO-001, BO-002).
 */
@Tag("unit")
class T07LlmAdminClientTest {

    /** Admin prefix of T07 behind the Gateway. */
    private static final String ADMIN = "/api/llm/admin";

    /** Model id used in the stubs. */
    private static final UUID MODEL_ID = UUID.fromString("9b1e2c3a-0000-4000-8000-000000000010");

    /** Credential id used in the deploy stub. */
    private static final UUID CREDENTIAL_ID = UUID.fromString("9b1e2c3a-0000-4000-8000-000000000020");

    /** Activate endpoint of the model used in the stubs. */
    private static final String ACTIVATE_URL = ADMIN + "/evaluator-models/" + MODEL_ID + "/activate";

    /** Deploy endpoint of the credential used in the stubs. */
    private static final String DEPLOY_URL = ADMIN + "/provider-credentials/" + CREDENTIAL_ID + "/deployments";

    /** Models endpoint of T07. */
    private static final String MODELS_URL = ADMIN + "/evaluator-models";

    /** Evaluator model as T07 answers it (DeploymentResponse), the active one. */
    private static final String MODEL_JSON = """
            {
              "id": "9b1e2c3a-0000-4000-8000-000000000010",
              "credential_id": "9b1e2c3a-0000-4000-8000-000000000020",
              "provider_key": "openai",
              "credential_name": "OpenAI plataforma",
              "model_id": "gpt-4o-mini",
              "state": "ACTIVE",
              "created_at": "2026-10-30T12:00:00Z",
              "candidate_slot": 1,
              "chat_verified_at": "2026-10-30T12:05:00Z",
              "capabilities": {"structured_json": "CERTIFIED"}
            }
            """;

    /** A candidate in slot 2 that never answered the admin chat. */
    private static final String UNVERIFIED_CANDIDATE_JSON = """
            {
              "id": "9b1e2c3a-0000-4000-8000-000000000011",
              "credential_id": "9b1e2c3a-0000-4000-8000-000000000020",
              "provider_key": "openai",
              "credential_name": "OpenAI plataforma",
              "model_id": "gpt-4o",
              "state": "CANDIDATE",
              "created_at": "2026-10-30T13:00:00Z",
              "candidate_slot": 2
            }
            """;

    /** A candidate in slot 3 that already answered the admin chat. */
    private static final String VERIFIED_CANDIDATE_JSON = """
            {
              "id": "9b1e2c3a-0000-4000-8000-000000000012",
              "credential_id": "9b1e2c3a-0000-4000-8000-000000000020",
              "provider_key": "anthropic",
              "credential_name": "Anthropic plataforma",
              "model_id": "claude-sonnet",
              "state": "CANDIDATE",
              "created_at": "2026-10-30T14:00:00Z",
              "candidate_slot": 3,
              "chat_verified_at": "2026-10-30T14:05:00Z"
            }
            """;

    /** The candidate T07 registers on a deploy, in the slot the client chose. */
    private static final String DEPLOYED_JSON = UNVERIFIED_CANDIDATE_JSON.replace("\"candidate_slot\": 2",
            "\"candidate_slot\": 1");

    /** WireMock scenario of two concurrent deploys. */
    private static final String DEPLOY_SCENARIO = "concurrent deploys";

    /** Scenario state once a deploy took slot 1. */
    private static final String SLOT_1_TAKEN = "slot 1 taken";

    /** Delay of T07 answers, so two unserialized deploys would overlap. */
    private static final int T07_DELAY_MS = 300;

    private WireMockServer gateway;
    private T07LlmAdminClient client;

    /**
     * In-process stand-in of the PostgreSQL advisory lock: same contract, one
     * JVM; a deploy that finds the lock taken fails fast with CONFLICT.
     */
    private static final class InProcessDeployLock implements EvaluatorDeployLock {

        private final ReentrantLock lock = new ReentrantLock();

        @Override
        public <T> T runExclusively(Supplier<T> action) {
            if (!lock.tryLock()) {
                throw new LlmModelException(HttpStatus.CONFLICT,
                        PostgresEvaluatorDeployLock.DEPLOY_IN_PROGRESS_MESSAGE);
            }
            try {
                return action.get();
            } finally {
                lock.unlock();
            }
        }
    }

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor("llm-service", "llm.golden-set.manage")).thenReturn("tok-1");
        T07ClientProperties properties = new T07ClientProperties();
        properties.setRetryBackoffMs(0);
        RestClient restClient = T07RestClientFactory.create(RestClient.builder(), gateway.baseUrl(),
                properties, tokenProvider);
        client = new T07LlmAdminClient(restClient, new T07ErrorTranslator(new ObjectMapper()),
                new InProcessDeployLock());
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    @Test
    @DisplayName("Listing the evaluator models maps the T07 answer to the facade DTO")
    void listEvaluatorModels_t07Answers_listIsMapped() {
        // GIVEN T07 answers its DeploymentPage with one evaluator model
        stubCandidates(MODEL_JSON);

        // WHEN
        List<LlmModelDto> models = client.listEvaluatorModels();

        // THEN the snake_case fields reach the facade; T07 sends no version nor settings
        assertEquals(1, models.size());
        assertEquals(MODEL_ID, models.get(0).getId());
        assertEquals("openai", models.get(0).getProvider());
        assertEquals("gpt-4o-mini", models.get(0).getModelName());
        assertNull(models.get(0).getModelVersion());
        assertEquals(LlmFunction.EVALUATOR, models.get(0).getFunction());
        assertEquals(LlmModelStatus.ACTIVE, models.get(0).getStatus());
        assertNull(models.get(0).getTemperature());
        assertNull(models.get(0).getMaxTokens());
    }

    @Test
    @DisplayName("The T07 state of each candidate maps to the facade status")
    void listEvaluatorModels_candidatesInEveryState_statusIsDerived() {
        // GIVEN the active model, an unverified candidate, a verified one and a disabled one
        String disabled = VERIFIED_CANDIDATE_JSON.replace("\"CANDIDATE\"", "\"DISABLED\"");
        stubCandidates(MODEL_JSON, UNVERIFIED_CANDIDATE_JSON, VERIFIED_CANDIDATE_JSON, disabled);

        // WHEN
        List<LlmModelDto> models = client.listEvaluatorModels();

        // THEN a candidate is approved only once it answered the admin chat
        assertThat(models).extracting(LlmModelDto::getStatus).containsExactly(LlmModelStatus.ACTIVE,
                LlmModelStatus.PENDING_REVIEW, LlmModelStatus.APPROVED, LlmModelStatus.RETIRED);
        assertThat(models).extracting(LlmModelDto::getFunction).containsOnly(LlmFunction.EVALUATOR);
        assertEquals("anthropic", models.get(2).getProvider());
        assertEquals("claude-sonnet", models.get(2).getModelName());
    }

    @Test
    @DisplayName("A page without items answers an empty catalog")
    void listEvaluatorModels_pageWithoutItems_returnsEmptyList() {
        // GIVEN T07 answers a page whose items are missing
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson("{}")));

        // WHEN
        List<LlmModelDto> models = client.listEvaluatorModels();

        // THEN
        assertTrue(models.isEmpty());
    }

    @Test
    @DisplayName("The active model is returned when T07 answers one")
    void findActiveModel_activeExists_returnsIt() {
        // GIVEN T07 answers the active model
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models/active"))
                .willReturn(okJson(MODEL_JSON)));

        // WHEN
        Optional<LlmModelDto> active = client.findActiveModel();

        // THEN
        assertTrue(active.isPresent());
        assertEquals(MODEL_ID, active.get().getId());
    }

    @Test
    @DisplayName("A 404 of T07 means there is no active model, not an error")
    void findActiveModel_noneActive_returnsEmpty() {
        // GIVEN T07 answers 404 for the active model
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models/active"))
                .willReturn(aResponse().withStatus(404)));

        // WHEN
        Optional<LlmModelDto> active = client.findActiveModel();

        // THEN
        assertTrue(active.isEmpty());
    }

    @Test
    @DisplayName("A 204 of T07 for the active model also means there is none")
    void findActiveModel_noContent_returnsEmpty() {
        // GIVEN T07 answers 204 without a body
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models/active"))
                .willReturn(aResponse().withStatus(204)));

        // WHEN
        Optional<LlmModelDto> active = client.findActiveModel();

        // THEN
        assertTrue(active.isEmpty());
    }

    @Test
    @DisplayName("A list without a body answers an empty catalog, never null")
    void listEvaluatorModels_noBody_returnsEmptyList() {
        // GIVEN T07 answers 200 without a body
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models"))
                .willReturn(ok()));

        // WHEN
        List<LlmModelDto> models = client.listEvaluatorModels();

        // THEN
        assertTrue(models.isEmpty());
    }

    @Test
    @DisplayName("An unreadable T07 answer maps to a 502, not to unavailable")
    void listEvaluatorModels_unreadableBody_throws502() {
        // GIVEN T07 answers 200 with a body that is not JSON
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models"))
                .willReturn(ok("not-json")));

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.listEvaluatorModels());

        // THEN the unreadable answer is a 502, not a 503
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("A connection failure of T07 maps to a 503 via ResourceAccessException")
    void findActiveModel_connectionReset_throws503() {
        // GIVEN the connection to T07 is reset
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models/active"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.findActiveModel());

        // THEN the unreachable T07 answers 503
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("An active model with an unknown status maps to a 502, not an NPE")
    void activateModel_unknownStatus_throws502() {
        // GIVEN T07 activates a model whose state the client does not know
        String unknownStatus = MODEL_JSON.replace("\"ACTIVE\"", "\"ARCHIVED\"");
        gateway.stubFor(post(urlEqualTo(ADMIN + "/evaluator-models/" + MODEL_ID + "/activate"))
                .willReturn(okJson(unknownStatus)));

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN the unreadable model is a 502
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Activating a model posts to its activate endpoint and maps the answer")
    void activateModel_t07Accepts_returnsTheActivatedModel() {
        // GIVEN T07 accepts the activation
        gateway.stubFor(post(urlEqualTo(ADMIN + "/evaluator-models/" + MODEL_ID + "/activate"))
                .willReturn(okJson(MODEL_JSON)));

        // WHEN
        LlmModelDto activated = client.activateModel(MODEL_ID);

        // THEN
        assertEquals(MODEL_ID, activated.getId());
        assertEquals(LlmModelStatus.ACTIVE, activated.getStatus());
    }

    @Test
    @DisplayName("Deleting a model calls its delete endpoint and succeeds on 204")
    void deleteModel_t07Answers204_doesNotThrow() {
        // GIVEN T07 answers 204
        gateway.stubFor(delete(urlEqualTo(ADMIN + "/evaluator-models/" + MODEL_ID))
                .willReturn(noContent()));

        // WHEN the deletion is requested
        Executable call = () -> client.deleteModel(MODEL_ID);

        // THEN it succeeds
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("Deploying a model posts the T07 CreateDeployment (model_id and slot) and maps the candidate")
    void deployModel_t07Accepts_returnsTheDeployedModel() {
        // GIVEN no candidate takes a slot and T07 accepts exactly its CreateDeployment
        stubCandidates();
        gateway.stubFor(post(urlEqualTo(DEPLOY_URL))
                .withRequestBody(equalToJson("{\"model_id\": \"gpt-4o\", \"slot\": 1}"))
                .willReturn(okJson(DEPLOYED_JSON)));
        DeployModelRequestDto request = DeployModelRequestDto.builder()
                .credentialId(CREDENTIAL_ID)
                .modelName("gpt-4o")
                .modelVersion("2024-07-18")
                .function(LlmFunction.EVALUATOR)
                .temperature(new BigDecimal("0.2"))
                .maxTokens(800)
                .build();

        // WHEN the deployment is requested
        LlmModelDto deployed = client.deployModel(request);

        // THEN the registered candidate is returned, pending its chat check
        assertEquals(UUID.fromString("9b1e2c3a-0000-4000-8000-000000000011"), deployed.getId());
        assertEquals("openai", deployed.getProvider());
        assertEquals("gpt-4o", deployed.getModelName());
        assertEquals(LlmFunction.EVALUATOR, deployed.getFunction());
        assertEquals(LlmModelStatus.PENDING_REVIEW, deployed.getStatus());
    }

    @Test
    @DisplayName("Deploying a model takes the lowest free candidate slot, never one in use")
    void deployModel_firstSlotTaken_sendsTheNextFreeSlot() {
        // GIVEN slots 1 and 3 are taken
        stubCandidates(MODEL_JSON, VERIFIED_CANDIDATE_JSON);
        gateway.stubFor(post(urlEqualTo(DEPLOY_URL))
                .withRequestBody(equalToJson("{\"model_id\": \"gpt-4o-mini\", \"slot\": 2}"))
                .willReturn(okJson(UNVERIFIED_CANDIDATE_JSON)));

        // WHEN the deployment is requested
        LlmModelDto deployed = client.deployModel(deployRequest());

        // THEN slot 2 was sent once
        assertEquals(UUID.fromString("9b1e2c3a-0000-4000-8000-000000000011"), deployed.getId());
        gateway.verify(1, postRequestedFor(urlEqualTo(DEPLOY_URL)));
    }

    @Test
    @DisplayName("Deploying a model with the three slots taken is a CONFLICT and never reaches T07")
    void deployModel_everySlotTaken_throwsConflictWithoutDeploying() {
        // GIVEN the three candidate slots are taken
        stubCandidates(MODEL_JSON, UNVERIFIED_CANDIDATE_JSON, VERIFIED_CANDIDATE_JSON);

        // WHEN the deployment is requested
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.deployModel(deployRequest()));

        // THEN no candidate was archived by a deploy over its slot
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        gateway.verify(0, postRequestedFor(urlEqualTo(DEPLOY_URL)));
    }

    @Test
    @DisplayName("Two concurrent deploys with slots 2 and 3 taken: one takes slot 1, the other gets CONFLICT")
    void deployModel_twoConcurrentDeploys_onlyOneTakesTheFreeSlot() throws Exception {
        // GIVEN slots 2 and 3 are taken, and T07 lists slot 1 as taken once a deploy took it
        // (the second deploy usually meets the lock; if it starts after the first ended, it sees slot 1 taken)
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario(DEPLOY_SCENARIO)
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson(page(UNVERIFIED_CANDIDATE_JSON, VERIFIED_CANDIDATE_JSON))
                        .withFixedDelay(T07_DELAY_MS)));
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).inScenario(DEPLOY_SCENARIO)
                .whenScenarioStateIs(SLOT_1_TAKEN)
                .willReturn(okJson(page(DEPLOYED_JSON, UNVERIFIED_CANDIDATE_JSON, VERIFIED_CANDIDATE_JSON))));
        gateway.stubFor(post(urlEqualTo(DEPLOY_URL)).inScenario(DEPLOY_SCENARIO)
                .withRequestBody(equalToJson("{\"model_id\": \"gpt-4o-mini\", \"slot\": 1}"))
                .willReturn(okJson(DEPLOYED_JSON).withFixedDelay(T07_DELAY_MS))
                .willSetStateTo(SLOT_1_TAKEN));
        CountDownLatch start = new CountDownLatch(1);
        Callable<LlmModelDto> deploy = () -> {
            start.await();
            return client.deployModel(deployRequest());
        };
        List<LlmModelDto> deployed = new ArrayList<>();
        List<LlmModelException> rejected = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // WHEN both deploys are released at once
            List<Future<LlmModelDto>> results = List.of(pool.submit(deploy), pool.submit(deploy));
            start.countDown();
            for (Future<LlmModelDto> result : results) {
                try {
                    deployed.add(result.get(10, TimeUnit.SECONDS));
                } catch (ExecutionException failure) {
                    rejected.add((LlmModelException) failure.getCause());
                }
            }
        } finally {
            pool.shutdownNow();
        }

        // THEN one deploy took slot 1, the other was rejected (lock held or no free slot left)
        // and slot 1 was posted once
        assertEquals(1, deployed.size());
        assertEquals(1, rejected.size());
        assertEquals(HttpStatus.CONFLICT, rejected.get(0).getStatusCode());
        gateway.verify(1, postRequestedFor(urlEqualTo(DEPLOY_URL)));
    }

    @Test
    @DisplayName("Deploying a model for a function other than EVALUATOR is a BAD_REQUEST without calling T07")
    void deployModel_notAnEvaluator_throwsBadRequestWithoutCallingT07() {
        // GIVEN a tutor model
        DeployModelRequestDto request = deployRequest();
        request.setFunction(LlmFunction.TUTOR);

        // WHEN the deployment is requested
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.deployModel(request));

        // THEN T07 only registers evaluator candidates
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals(0, gateway.getAllServeEvents().size());
    }

    @Test
    @DisplayName("A model with an unknown status is skipped, not fatal")
    void listEvaluatorModels_unknownStatus_skipsTheModel() {
        // GIVEN one of the two models carries a state the client does not know
        String unknownStatus = UNVERIFIED_CANDIDATE_JSON.replace("\"CANDIDATE\"", "\"ARCHIVED\"");
        stubCandidates(MODEL_JSON, unknownStatus);

        // WHEN the catalog is listed
        List<LlmModelDto> models = client.listEvaluatorModels();

        // THEN only the readable model is listed
        assertEquals(1, models.size());
        assertEquals(MODEL_ID, models.get(0).getId());
    }

    @Test
    @DisplayName("A 409 of T07 maps to a CONFLICT LlmModelException (RFC 7807)")
    void activateModel_t07Conflict_throwsConflict() {
        // GIVEN T07 rejects the activation with a 409 problem+json
        gateway.stubFor(post(urlEqualTo(ADMIN + "/evaluator-models/" + MODEL_ID + "/activate"))
                .willReturn(aResponse()
                        .withStatus(409)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("""
                                {
                                  "type": "about:blank",
                                  "title": "Conflict",
                                  "detail": "A model is already ACTIVE for this function"
                                }
                                """)));

        // WHEN the activation is attempted
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN the conflict reaches the ADMIN
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    @DisplayName("An unavailable T07 maps to a 503 LlmModelException")
    void listEvaluatorModels_t07Down_throws503() {
        // GIVEN T07 answers 503
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models"))
                .willReturn(aResponse().withStatus(503)));

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.listEvaluatorModels());

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("A 401 of T07 is the Backoffice credential problem and maps to 502")
    void listEvaluatorModels_t07RejectsCredentials_throws502() {
        // GIVEN T07 refuses the service token
        gateway.stubFor(get(urlEqualTo(ADMIN + "/evaluator-models"))
                .willReturn(aResponse().withStatus(401)));

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.listEvaluatorModels());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("An active model without an id maps to a 502, not an NPE")
    void activateModel_nullId_throws502() {
        // GIVEN T07 answers a model whose id is null
        String nullId = MODEL_JSON.replace("\"9b1e2c3a-0000-4000-8000-000000000010\"", "null");
        gateway.stubFor(post(urlEqualTo(ADMIN + "/evaluator-models/" + MODEL_ID + "/activate"))
                .willReturn(okJson(nullId)));

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN the unreadable model is a 502
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("A model with a null status is skipped in the catalog, not fatal")
    void listEvaluatorModels_nullStatus_skipsTheModel() {
        // GIVEN one of the two models has a null state
        String nullStatus = UNVERIFIED_CANDIDATE_JSON.replace("\"CANDIDATE\"", "null");
        stubCandidates(MODEL_JSON, nullStatus);

        // WHEN
        List<LlmModelDto> models = client.listEvaluatorModels();

        // THEN only the readable model is listed
        assertEquals(1, models.size());
        assertEquals(MODEL_ID, models.get(0).getId());
    }

    @Test
    @DisplayName("Activating a model sends the Backoffice service token as Bearer")
    void activateModel_t07Accepts_sendsTheServiceToken() {
        // GIVEN T07 accepts the activation
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL))
                .willReturn(okJson(MODEL_JSON)));

        // WHEN the model is activated
        client.activateModel(MODEL_ID);

        // THEN the single call carried the token of the Backoffice
        gateway.verify(1, postRequestedFor(urlEqualTo(ACTIVATE_URL))
                .withHeader("Authorization", equalTo("Bearer tok-1")));
    }

    @Test
    @DisplayName("Activating a model while T07 answers 503 maps to SERVICE_UNAVAILABLE and is not retried")
    void activateModel_t07Down_throws503WithoutRetry() {
        // GIVEN T07 answers 503
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL))
                .willReturn(aResponse().withStatus(503)));

        // WHEN the activation is attempted
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN the ADMIN gets a 503 and the activation reached T07 exactly once
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        gateway.verify(1, postRequestedFor(urlEqualTo(ACTIVATE_URL)));
    }

    @Test
    @DisplayName("Activating a model when the connection to T07 is reset maps to 503 and is not retried")
    void activateModel_connectionReset_throws503WithoutRetry() {
        // GIVEN the connection to T07 is reset during the activation
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN the activation is attempted
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN the unreachable T07 answers 503 and no second activation was sent
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        gateway.verify(1, postRequestedFor(urlEqualTo(ACTIVATE_URL)));
    }

    @Test
    @DisplayName("Activating an unknown model maps the T07 404 to NOT_FOUND, not to an empty result")
    void activateModel_unknownModel_throwsNotFound() {
        // GIVEN T07 does not know the model
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL))
                .willReturn(problem(404, "not_found", "Model not found")));

        // WHEN the activation is attempted
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN the ADMIN gets a 404 with the reason of T07
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertTrue(exception.getReason().contains("Model not found"));
    }

    @Test
    @DisplayName("Activating a disabled model maps the T07 409 deployment_disabled to CONFLICT with its detail")
    void activateModel_deploymentDisabled_throwsConflictWithDetail() {
        // GIVEN T07 rejects the activation because the deployment is disabled
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL))
                .willReturn(problem(409, "deployment_disabled", "The deployment is disabled")));

        // WHEN the activation is attempted
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN the conflict reaches the ADMIN with the reason of T07
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("The deployment is disabled"));
    }

    @Test
    @DisplayName("Activating a model when T07 refuses the service token maps to BAD_GATEWAY")
    void activateModel_t07RejectsCredentials_throws502() {
        // GIVEN T07 refuses the service token of the Backoffice
        gateway.stubFor(post(urlEqualTo(ACTIVATE_URL))
                .willReturn(aResponse().withStatus(401)));

        // WHEN the activation is attempted
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.activateModel(MODEL_ID));

        // THEN it is our credential problem, not a login problem of the ADMIN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        // the 401 renews the token and the same activation is sent once more
        gateway.verify(2, postRequestedFor(urlEqualTo(ACTIVATE_URL)));
    }

    @Test
    @DisplayName("Deploying a model with a disabled credential maps the T07 409 to CONFLICT with its detail")
    void deployModel_credentialNotActive_throwsConflictWithDetail() {
        // GIVEN T07 rejects the deployment because the credential is disabled
        stubCandidates();
        gateway.stubFor(post(urlEqualTo(DEPLOY_URL))
                .willReturn(problem(409, "provider_credential_not_active", "The credential is disabled")));

        // WHEN the deployment is requested
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.deployModel(deployRequest()));

        // THEN the conflict reaches the ADMIN with the reason of T07
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("The credential is disabled"));
    }

    @Test
    @DisplayName("Deploying a model with an unknown credential maps the T07 404 to NOT_FOUND")
    void deployModel_unknownCredential_throwsNotFound() {
        // GIVEN T07 does not know the credential
        stubCandidates();
        gateway.stubFor(post(urlEqualTo(DEPLOY_URL))
                .willReturn(problem(404, "not_found", "Credential not found")));

        // WHEN the deployment is requested
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> client.deployModel(deployRequest()));

        // THEN the ADMIN gets a 404 with the reason of T07
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertTrue(exception.getReason().contains("Credential not found"));
    }

    private void stubCandidates(String... models) {
        gateway.stubFor(get(urlEqualTo(MODELS_URL)).willReturn(okJson(page(models))));
    }

    private static String page(String... models) {
        return "{\"items\": [" + String.join(",", models) + "]}";
    }

    private static ResponseDefinitionBuilder problem(int status, String errorCode, String detail) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"T07 problem\",\"status\":" + status
                        + ",\"error\":\"" + errorCode + "\",\"detail\":\"" + detail + "\"}");
    }

    private static DeployModelRequestDto deployRequest() {
        return DeployModelRequestDto.builder()
                .credentialId(CREDENTIAL_ID)
                .modelName("gpt-4o-mini")
                .modelVersion("2024-07-18")
                .function(LlmFunction.EVALUATOR)
                .temperature(new BigDecimal("0.2"))
                .maxTokens(800)
                .build();
    }
}
