package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;

import ar.edu.utn.frc.tup.p4.configs.LlmClientConfig;
import ar.edu.utn.frc.tup.p4.configs.LlmClientProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.LlmCorrectionPort;
import ar.edu.utn.frc.tup.p4.services.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU91 (#8455): el puerto hacia el Tema 07 pide la sugerencia de una respuesta abierta.
 *
 * <p>El "gateway" es un servidor HTTP del JDK con el path real del Tema 07 y el del token. Las respuestas
 * son las del esquema {@code OpenAnswerCorrection} de {@code llm-service.openapi.yaml} 4.14.0 (PR tpi-llm#287)
 * con sus nombres exactos: si nuestro DTO no coincidiera, falla aca y no en produccion.</p>
 */
@ExtendWith(OutputCaptureExtension.class)
class LlmCorrectionClientTest {

    private static final UUID COHORT = UUID.fromString("3f2c1a9e-5b7d-4e8f-9a01-2b3c4d5e6f70");
    private static final UUID ORGANIZATION = UUID.fromString("6e5d4c3b-2a19-4f08-8e7d-6c5b4a392817");
    private static final UUID GENERATION = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
    private static final UUID KEY = UUID.fromString("0b6f3a52-1d4e-5c8a-9f2b-3e4d5c6b7a81");

    /** El path del Tema 07 detras del gateway, el de application.properties. */
    private static final String PATH = "/api/llm/v1/courses/{courseCohortId}/open-answer-corrections";

    /** Tiempo limite de lectura. Corto para el caso lento, con margen para el arranque en frio de la JVM. */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(1);

    /** La respuesta del ejemplo del contrato. */
    private static final String SUGGESTION = """
            {"correct": true, "needs_review": true, "review_reason": "FULL_COVERAGE", "correction_path": "NO_AI",
             "reference_kind": "GENERATOR_SOURCE", "coverage": 0.8,
             "matched_terms": ["transaccion", "concurrentes"], "missing_terms": ["intermedios"],
             "suspect_answer": false, "corrector_version": "open-answer-no-ai-v1", "campo_futuro": 1}""";

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final AtomicInteger llmCalls = new AtomicInteger();
    private final AtomicInteger tokenCalls = new AtomicInteger();
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
    private final AtomicReference<String> lastKey = new AtomicReference<>();
    private final AtomicReference<String> lastRequestId = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastQuery = new AtomicReference<>();
    private final AtomicReference<UUID> tokenOrganization = new AtomicReference<>();
    private final AtomicReference<Responder> llm = new AtomicReference<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final List<HttpClient> httpClients = new ArrayList<>();

    private HttpServer server;
    private ExecutorService executor;
    private LlmClientProperties properties;
    private ServiceTokenProvider tokens;
    private RestClient restClient;
    private LlmCorrectionClient port;

    /** Una respuesta del Tema 07. */
    @FunctionalInterface
    interface Responder {
        void respond(HttpExchange exchange) throws IOException;
    }

    @Test
    @DisplayName("COR-07 / HU91-CA3: el 429 del POST es transitorio sin reintento inmediato")
    void aRateLimitedPostCanBeRetriedLater() {
        llm.set(exchange -> respond(exchange, HttpStatus.TOO_MANY_REQUESTS, "{}"));

        final LlmCorrectionPort.Unavailable outcome = assertInstanceOf(LlmCorrectionPort.Unavailable.class,
                port.suggest(ORGANIZATION, COHORT, request(), KEY));

        assertEquals(LlmCorrectionPort.Failure.RATE_LIMITED, outcome.failure());
        assertTrue(outcome.failure().retryable());
        assertEquals(1, llmCalls.get());
        assertEquals(KEY.toString(), lastKey.get());
    }

    @BeforeEach
    void startFakeGateway() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext(ServiceTokenClient.TOKEN_PATH, exchange -> respond(exchange, HttpStatus.OK,
                "{\"access_token\":\"token-" + tokenCalls.incrementAndGet()
                        + "\",\"token_type\":\"Bearer\",\"expires_in\":300}"));
        server.createContext("/api/llm/v1/courses/" + COHORT + "/open-answer-corrections", exchange -> {
            llmCalls.incrementAndGet();
            lastAuthorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            lastKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            lastRequestId.set(exchange.getRequestHeaders().getFirst(IdentityHeaders.REQUEST_ID));
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            lastQuery.set(exchange.getRequestURI().getRawQuery());
            llm.get().respond(exchange);
        });
        server.start();

        final URI gateway = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        properties = new LlmClientProperties(gateway, Duration.ofMillis(200), READ_TIMEOUT,
                PATH, "llm-service", "llm.open-answer.grade");
        final ServiceTokenProperties tokenProperties = new ServiceTokenProperties(gateway,
                "theoretical-challenge-service", "secreto-de-prueba", Duration.ofMillis(200), READ_TIMEOUT,
                Duration.ofSeconds(30));

        final LlmClientConfig llmConfig = new LlmClientConfig();
        final HttpClient llmHttp = llmConfig.llmHttpClient(properties);
        final ServiceTokenClientConfig tokenConfig = new ServiceTokenClientConfig();
        final HttpClient tokenHttp = tokenConfig.serviceTokenHttpClient(tokenProperties);
        httpClients.add(llmHttp);
        httpClients.add(tokenHttp);

        final ServiceTokenClient localTokenHarness = new ServiceTokenClient(tokenProperties,
                tokenConfig.serviceTokenRestClient(RestClient.builder(), tokenHttp, tokenProperties), Clock.systemUTC());
        tokens = (audience, scopes, onBehalfOf, organizationId) -> {
            tokenOrganization.set(organizationId);
            return localTokenHarness.token(new ServiceTokenGrant(audience, scopes.iterator().next()));
        };
        restClient = llmConfig.llmRestClient(RestClient.builder(), llmHttp, properties);
        port = new LlmCorrectionClient(restClient, tokens, properties,
                registry);
    }

    @AfterEach
    void stopFakeGateway() {
        release.countDown();
        server.stop(0);
        executor.shutdownNow();
        httpClients.forEach(HttpClient::close);
    }

    @Test
    @DisplayName("HU91-CA1 #8455: el Tema 07 responde la sugerencia y se usa con su motivo y sus terminos")
    void aSuggestionIsReturned() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        final LlmCorrectionPort.Outcome outcome = port.suggest(ORGANIZATION, COHORT, request(), KEY);

        final OpenAnswerCorrectionResponse correction = assertInstanceOf(LlmCorrectionPort.Suggested.class, outcome).correction();
        assertEquals(true, correction.correct());
        assertEquals("FULL_COVERAGE", correction.reviewReason());
        assertEquals(List.of("transaccion", "concurrentes"), correction.matchedTerms());
        assertEquals(List.of("intermedios"), correction.missingTerms());
        assertEquals(false, correction.suspectAnswer());
        assertEquals("open-answer-no-ai-v1", correction.correctorVersion());
        assertEquals(1.0, outcome(LlmCorrectionClient.SUGGESTED_TAG));
    }

    @Test
    @DisplayName("HU91 / LLM-EP12-H02: se lee la respuesta del camino con IA, con needs_review false del juez")
    void anAiSuggestionIsRead() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, """
                {"correct": true, "needs_review": false, "review_reason": "JUDGED_CONFIDENT", "correction_path": "AI",
                 "reference_kind": "GENERATOR_SOURCE", "coverage": 0.5, "matched_terms": ["transaccion"],
                 "missing_terms": ["intermedios"], "suspect_answer": false, "corrector_version": "open-answer-ai-v1"}"""));

        final OpenAnswerCorrectionResponse correction = assertInstanceOf(LlmCorrectionPort.Suggested.class,
                port.suggest(ORGANIZATION, COHORT, request(), KEY)).correction();

        assertEquals("JUDGED_CONFIDENT", correction.reviewReason());
        assertEquals(false, correction.needsReview());
        assertEquals("AI", correction.correctionPath());
    }

    @Test
    @DisplayName("D19: se lee la respuesta APPLIED del camino con IA por rubrica, con score, justification, prompt y modelo")
    void anAppliedRubricSuggestionIsRead() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, """
                {"correct": true, "needs_review": true, "review_reason": "RUBRIC_MET", "correction_path": "AI",
                 "reference_kind": "RUBRIC", "suspect_answer": false, "corrector_version": "open-answer-ai-v2",
                 "ai_outcome": "APPLIED", "score": 0.75, "justification": "Cumple la rubrica",
                 "prompt_version": "p-7", "model": "modelo-x"}"""));

        final OpenAnswerCorrectionResponse correction = assertInstanceOf(LlmCorrectionPort.Suggested.class,
                port.suggest(ORGANIZATION, COHORT, request(), KEY)).correction();

        assertEquals("RUBRIC_MET", correction.reviewReason());
        assertEquals("APPLIED", correction.aiOutcome());
        assertEquals(0.75, correction.score());
        assertEquals("Cumple la rubrica", correction.justification());
        assertEquals("p-7", correction.promptVersion());
        assertEquals("modelo-x", correction.model());
        assertNull(correction.criteriaScores());
    }

    @Test
    @DisplayName("D24 T-R3: se lee criteria_scores de la 4.36.0, en orden y con el peso decimal")
    void theCriteriaScoresAreRead() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, """
                {"correct": true, "needs_review": true, "review_reason": "RUBRIC_MET", "correction_path": "AI",
                 "reference_kind": "RUBRIC", "suspect_answer": false, "corrector_version": "open-answer-ai-v3",
                 "ai_outcome": "APPLIED", "score": 0.83, "justification": "Cumple casi todo",
                 "prompt_version": "open-answer-rubric-v2", "model": "modelo-x",
                 "criteria_scores": [
                   {"key": "concepto", "name": "Concepto", "weight": 66.7, "score": 1.0, "justification": "Bien"},
                   {"key": "ejemplo", "name": "Ejemplo", "weight": 33.3, "score": 0.5, "justification": "Flojo"}]}"""));

        final OpenAnswerCorrectionResponse correction = assertInstanceOf(LlmCorrectionPort.Suggested.class,
                port.suggest(ORGANIZATION, COHORT, request(), KEY)).correction();

        assertEquals(2, correction.criteriaScores().size());
        assertEquals("concepto", correction.criteriaScores().getFirst().key());
        assertEquals(0, new BigDecimal("66.7").compareTo(correction.criteriaScores().getFirst().weight()));
        assertEquals(0.5, correction.criteriaScores().get(1).score());
        assertEquals("Flojo", correction.criteriaScores().get(1).justification());
    }

    @Test
    @DisplayName("HU112: a service token request carries the content organization as organization_id")
    void theOrganizationTravelsAsAQueryParameter() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, request(), KEY);

        assertEquals("organization_id=" + ORGANIZATION, lastQuery.get());
    }

    @Test
    @DisplayName("HU112: organization query replaces a configured value and preserves other query parameters")
    void organizationQueryReplacesConfiguredValue() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));
        final LlmClientProperties propertiesWithQuery = new LlmClientProperties(properties.gatewayUrl(),
                properties.connectTimeout(), properties.readTimeout(),
                PATH + "?mode=existing&organization_id=stale", properties.audience(), properties.scope());
        final LlmCorrectionClient client = new LlmCorrectionClient(restClient, tokens, propertiesWithQuery, registry);

        client.suggest(ORGANIZATION, COHORT, request(), KEY);

        assertEquals("mode=existing&organization_id=" + ORGANIZATION, lastQuery.get());
    }

    @Test
    @DisplayName("HU112: a request without an organization never reaches LLM")
    void aMissingOrganizationNeverReachesLlm() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        assertThrows(NullPointerException.class, () -> port.suggest(null, COHORT, request(), KEY));

        assertEquals(0, llmCalls.get());
        assertEquals(0, tokenCalls.get());
    }

    @Test
    @DisplayName("D19: el cuerpo lleva grading_instructions y rubric_ref cuando la pregunta los tiene")
    void theBodyCarriesTheTeacherRubric() throws IOException {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, new OpenAnswerCorrectionRequest("Que es una pila?", "Una estructura LIFO", "Modelo",
                "Evalua la claridad", new OpenAnswerCorrectionRequest.RubricRef("r-9", 3),
                new OpenAnswerCorrectionRequest.Origin(GENERATION, 3), null, null, null, null, null), KEY);

        final JsonNode body = mapper.readTree(lastBody.get());
        assertEquals(Set.of("question_statement", "student_answer", "reference_answer", "grading_instructions",
                "rubric_ref", "origin"), names(body));
        assertEquals(Set.of("id", "version"), names(body.get("rubric_ref")));
        assertEquals("r-9", body.get("rubric_ref").get("id").stringValue());
    }

    @Test
    @DisplayName("HU123: con la IA apagada en la pregunta el cuerpo lleva ai_correction=false como booleano")
    void theBodyCarriesAiCorrectionFalse() throws IOException {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, new OpenAnswerCorrectionRequest("Que es una pila?", "Una estructura LIFO",
                null, null, null, null, null, Boolean.FALSE, null, null, null), KEY);

        final JsonNode body = mapper.readTree(lastBody.get());
        assertEquals(Set.of("question_statement", "student_answer", "ai_correction"), names(body));
        assertTrue(body.get("ai_correction").isBoolean());
        assertFalse(body.get("ai_correction").booleanValue());
    }

    @Test
    @DisplayName("Re-analisis: el cuerpo lleva teacher_context solo cuando el profesor mando una aclaracion")
    void theBodyCarriesTheTeacherContext() throws IOException {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, new OpenAnswerCorrectionRequest("Que es una pila?", "Una estructura LIFO",
                null, null, null, null, null, null, null, null, null).withTeacherContext("Solo pedia dos ejemplos"), KEY);

        final JsonNode body = mapper.readTree(lastBody.get());
        assertEquals(Set.of("question_statement", "student_answer", "teacher_context"), names(body));
        assertEquals("Solo pedia dos ejemplos", body.get("teacher_context").stringValue());
    }

    @Test
    @DisplayName("D24 T-R2: el cuerpo lleva criteria con key, name, description y weight decimal, junto con grading_instructions")
    void theBodyCarriesTheCriteria() throws IOException {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, new OpenAnswerCorrectionRequest("Que es una pila?", "Una estructura LIFO", null,
                "No penalizar la ortografia", null, null, List.of(
                        new OpenAnswerCorrectionRequest.Criterion("concepto", "Concepto", "Explica que es",
                                new BigDecimal("33.3")),
                        new OpenAnswerCorrectionRequest.Criterion("ejemplo", "Ejemplo", "Da un ejemplo",
                                new BigDecimal("66.7"))), null, null, null, null), KEY);

        final JsonNode body = mapper.readTree(lastBody.get());
        assertEquals(Set.of("question_statement", "student_answer", "grading_instructions", "criteria"), names(body));
        assertEquals(2, body.get("criteria").size());
        assertEquals(Set.of("key", "name", "description", "weight"), names(body.get("criteria").get(0)));
        assertEquals("concepto", body.get("criteria").get(0).get("key").stringValue());
        assertEquals("Explica que es", body.get("criteria").get(0).get("description").stringValue());
        // El peso viaja como numero JSON, no como texto, y sin perder el decimal.
        assertTrue(body.get("criteria").get(1).get("weight").isNumber());
        assertEquals(0, new BigDecimal("66.7").compareTo(body.get("criteria").get(1).get("weight").decimalValue()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNAVAILABLE", "UN_VALOR_NUEVO"})
    @DisplayName("D19/D20: un ai_outcome UNAVAILABLE o desconocido llega como 200 pero es reintentable, no una sugerencia")
    void anUnavailableAiOutcomeIsRetryable(final String aiOutcome) {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, """
                {"needs_review": true, "corrector_version": "open-answer-ai-v2", "ai_outcome": "%s"}"""
                .formatted(aiOutcome)));

        final LlmCorrectionPort.Outcome outcome = port.suggest(ORGANIZATION, COHORT, request(), KEY);

        final LlmCorrectionPort.Unavailable unavailable = assertInstanceOf(LlmCorrectionPort.Unavailable.class, outcome);
        assertEquals(LlmCorrectionPort.Failure.AI_UNAVAILABLE, unavailable.failure());
        assertTrue(unavailable.failure().retryable(), "una falla tecnica de la IA se reintenta con la misma clave");
        assertEquals(1.0, outcome(LlmCorrectionPort.Failure.AI_UNAVAILABLE.tag()));
    }

    @Test
    @DisplayName("HU91 respaldo lexico: un ai_outcome UNAVAILABLE con el veredicto sin IA llega como AiUnavailable")
    void anUnavailableAiOutcomeWithTheLexicalVerdictIsAFallback() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, """
                {"correct": true, "needs_review": true, "review_reason": "FULL_COVERAGE", "correction_path": "NO_AI",
                 "coverage": 0.9, "matched_terms": ["pila"], "missing_terms": [],
                 "corrector_version": "open-answer-no-ai-v1", "ai_outcome": "UNAVAILABLE"}"""));

        final LlmCorrectionPort.Outcome outcome = port.suggest(ORGANIZATION, COHORT, request(), KEY);

        final LlmCorrectionPort.AiUnavailable fallback = assertInstanceOf(LlmCorrectionPort.AiUnavailable.class, outcome);
        assertEquals(Boolean.TRUE, fallback.correction().correct());
        assertEquals("FULL_COVERAGE", fallback.correction().reviewReason());
        assertEquals("NO_AI", fallback.correction().correctionPath());
        assertEquals(1.0, outcome(LlmCorrectionPort.Failure.AI_UNAVAILABLE.tag()), "la metrica sigue contando ai_unavailable");
        assertEquals(0.0, outcome(LlmCorrectionClient.SUGGESTED_TAG), "no es una sugerencia de la IA");
    }

    /**
     * @param body una respuesta UNAVAILABLE a la que le falta correct o review_reason
     */
    @ParameterizedTest
    @ValueSource(strings = {
        "{\"correct\": true, \"ai_outcome\": \"UNAVAILABLE\"}",
        "{\"review_reason\": \"FULL_COVERAGE\", \"ai_outcome\": \"UNAVAILABLE\"}"})
    @DisplayName("HU91 respaldo lexico: un ai_outcome UNAVAILABLE sin correct o sin review_reason sigue como AI_UNAVAILABLE")
    void anUnavailableAiOutcomeWithoutTheVerdictIsNoFallback(final String body) {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, body));

        final LlmCorrectionPort.Outcome outcome = port.suggest(ORGANIZATION, COHORT, request(), KEY);

        assertEquals(LlmCorrectionPort.Failure.AI_UNAVAILABLE,
                assertInstanceOf(LlmCorrectionPort.Unavailable.class, outcome).failure());
        assertEquals(1.0, outcome(LlmCorrectionPort.Failure.AI_UNAVAILABLE.tag()));
    }

    @Test
    @DisplayName("Avisos de IA (4.70.0): el respaldo por terminos trae el corte de politica del Tema 07")
    void aFallbackCarriesThePolicyReason() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, """
                {"correct": true, "needs_review": true, "review_reason": "FULL_COVERAGE", "correction_path": "NO_AI",
                 "corrector_version": "open-answer-no-ai-v1", "ai_outcome": "UNAVAILABLE",
                 "unavailable_reason": "KEY_NO_BALANCE"}"""));

        final LlmCorrectionPort.Outcome outcome = port.suggest(ORGANIZATION, COHORT, request(), KEY);

        final LlmCorrectionPort.AiUnavailable fallback = assertInstanceOf(LlmCorrectionPort.AiUnavailable.class, outcome);
        assertEquals("KEY_NO_BALANCE", fallback.correction().unavailableReason());
        assertEquals(AiUnavailableReason.TEACHER_KEY_NO_BALANCE, fallback.reason());
    }

    @Test
    @DisplayName("Avisos de IA (4.70.0): sin el veredicto, el corte de politica viaja en la falla AI_UNAVAILABLE")
    void anUnavailableWithoutVerdictCarriesThePolicyReason() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, """
                {"ai_outcome": "UNAVAILABLE", "unavailable_reason": "FUNCTION_OFF"}"""));

        final LlmCorrectionPort.Outcome outcome = port.suggest(ORGANIZATION, COHORT, request(), KEY);

        final LlmCorrectionPort.Unavailable unavailable = assertInstanceOf(LlmCorrectionPort.Unavailable.class, outcome);
        assertEquals(LlmCorrectionPort.Failure.AI_UNAVAILABLE, unavailable.failure());
        assertEquals(AiUnavailableReason.FUNCTION_OFF, unavailable.reason());
        assertEquals(1.0, outcome(LlmCorrectionPort.Failure.AI_UNAVAILABLE.tag()), "se cuenta una sola vez");
    }

    @Test
    @DisplayName("HU91 #8455: el pedido va al path de la cohorte con el token propio, la clave y un X-Request-Id")
    void requestFollowsTheLlmContract() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, request(), KEY);

        assertEquals("Bearer token-1", lastAuthorization.get());
        assertEquals(KEY.toString(), lastKey.get());
        assertNotNull(lastRequestId.get(), "el contrato exige X-Request-Id y no hay una request que propagar");
    }

    @Test
    @DisplayName("HU91-CA4 #8455: el cuerpo lleva solo la pregunta, la respuesta, la referencia y el origen")
    void theBodyCarriesNoStudentData() throws IOException {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, request(), KEY);

        final JsonNode body = mapper.readTree(lastBody.get());
        assertEquals(Set.of("question_statement", "student_answer", "reference_answer", "origin"), names(body));
        assertEquals(Set.of("generation_request_id", "position"), names(body.get("origin")));
        assertEquals(GENERATION.toString(), body.get("origin").get("generation_request_id").stringValue());
    }

    @Test
    @DisplayName("HU91 #8455: un campo sin valor no viaja, como pide el contrato")
    void absentFieldsAreOmitted() throws IOException {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        port.suggest(ORGANIZATION, COHORT, new OpenAnswerCorrectionRequest("Que es una pila?", "Una estructura LIFO", null,
                null, null, new OpenAnswerCorrectionRequest.Origin(GENERATION, 3), null, null, null, null, null), KEY);

        assertEquals(Set.of("question_statement", "student_answer", "origin"), names(mapper.readTree(lastBody.get())));
    }

    @Test
    @DisplayName("HU91-CA6 #8455: el 409 request_in_progress se informa como en curso, para reintentar con la misma clave")
    void conflictMeansInProgress() {
        llm.set(exchange -> respond(exchange, HttpStatus.CONFLICT,
                "{\"error\":\"request_in_progress\",\"request_id\":\"req-1\"}"));

        assertInstanceOf(LlmCorrectionPort.InProgress.class, port.suggest(ORGANIZATION, COHORT, request(), KEY));
        assertEquals(1.0, outcome(LlmCorrectionClient.IN_PROGRESS_TAG));
    }

    @Test
    @DisplayName("HU91-CA3 #8455: con la ruta apagada (404) no hay sugerencia")
    void aDisabledRouteGivesNoSuggestion() {
        llm.set(exchange -> respond(exchange, HttpStatus.NOT_FOUND, "{}"));

        assertFailure(LlmCorrectionPort.Failure.DISABLED, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    /**
     * @param status un 4xx que no es 401, 403, 404 ni 409
     */
    @ParameterizedTest(name = "status {0}")
    @ValueSource(ints = {400, 422})
    @DisplayName("HU91-CA3 #8455: un 400 o el 422 idempotency_key_reused no dan sugerencia")
    void aClientErrorGivesNoSuggestion(final int status) {
        llm.set(exchange -> respond(exchange, HttpStatus.valueOf(status), "{\"error\":\"validation_error\"}"));

        assertFailure(LlmCorrectionPort.Failure.CLIENT_ERROR, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    /**
     * @param status un 5xx
     */
    @ParameterizedTest(name = "status {0}")
    @ValueSource(ints = {500, 503})
    @DisplayName("HU91-CA3 escenario 3 #8458: si el Tema 07 falla con 5xx no hay sugerencia")
    void aServerErrorGivesNoSuggestion(final int status) {
        llm.set(exchange -> respond(exchange, HttpStatus.valueOf(status), "{}"));

        assertFailure(LlmCorrectionPort.Failure.SERVER_ERROR, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    @Test
    @DisplayName("HU91-CA3 escenario 3 #8458: si el Tema 07 no responde a tiempo no hay sugerencia")
    void aSlowLlmGivesNoSuggestion() {
        llm.set(exchange -> {
            try {
                release.await(READ_TIMEOUT.multipliedBy(3).toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, HttpStatus.OK, SUGGESTION);
        });

        assertFailure(LlmCorrectionPort.Failure.TRANSPORT, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    @Test
    @DisplayName("HU91-CA3 escenario 3 #8458: si el gateway no atiende no hay sugerencia")
    void anUnreachableLlmGivesNoSuggestion() {
        // El primer pedido deja el token guardado: el segundo ya no lo pide y falla al conectar.
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));
        port.suggest(ORGANIZATION, COHORT, request(), KEY);
        server.stop(0);

        assertFailure(LlmCorrectionPort.Failure.TRANSPORT, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    @Test
    @DisplayName("HU91-CA3 #8458: sin token de servicio no se llama al Tema 07 y no hay sugerencia")
    void withoutTokenTheLlmIsNotCalled() {
        server.removeContext(ServiceTokenClient.TOKEN_PATH);
        server.createContext(ServiceTokenClient.TOKEN_PATH, exchange -> respond(exchange,
                HttpStatus.SERVICE_UNAVAILABLE, "{}"));

        assertFailure(LlmCorrectionPort.Failure.TOKEN, port.suggest(ORGANIZATION, COHORT, request(), KEY));
        assertEquals(0, llmCalls.get());
    }

    @Test
    @DisplayName("HU91 #8455: un 401 del destino no invalida el token del proveedor compartido")
    void anUnauthorizedTokenIsRejectedWithoutRetry() {
        llm.set(exchange -> respond(exchange, HttpStatus.UNAUTHORIZED, "{}"));

        assertFailure(LlmCorrectionPort.Failure.REJECTED, port.suggest(ORGANIZATION, COHORT, request(), KEY));
        assertEquals(1, llmCalls.get());
        assertEquals("Bearer token-1", lastAuthorization.get());
    }

    @Test
    @DisplayName("P8: el token y el query de LLM usan la organización persistida")
    void theLlmTokenAndQueryUseThePersistedOrganization() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));

        assertInstanceOf(LlmCorrectionPort.Suggested.class, port.suggest(ORGANIZATION, COHORT, request(), KEY));

        assertEquals(ORGANIZATION, tokenOrganization.get());
        assertEquals("organization_id=" + ORGANIZATION, lastQuery.get());
    }

    @Test
    @DisplayName("HU91 #8455: un segundo 401 o un 403 es un rechazo de nuestro token y no da sugerencia")
    void aRejectedTokenGivesNoSuggestion() {
        llm.set(exchange -> respond(exchange, HttpStatus.UNAUTHORIZED, "{}"));
        assertFailure(LlmCorrectionPort.Failure.REJECTED, port.suggest(ORGANIZATION, COHORT, request(), KEY));
        assertEquals(1, llmCalls.get());

        llm.set(exchange -> respond(exchange, HttpStatus.FORBIDDEN, "{}"));
        assertFailure(LlmCorrectionPort.Failure.REJECTED, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    @Test
    @DisplayName("HU91 #8455: un 200 sin review_reason no se usa como sugerencia")
    void aSuggestionWithoutReasonIsInvalid() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, "{\"correct\": true, \"needs_review\": true}"));

        assertFailure(LlmCorrectionPort.Failure.INVALID_RESPONSE, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    @Test
    @DisplayName("HU91 #8455: un 200 con JSON roto no se usa como sugerencia")
    void aBrokenBodyIsInvalid() {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, "{\"correct\": tr"));

        assertFailure(LlmCorrectionPort.Failure.INVALID_RESPONSE, port.suggest(ORGANIZATION, COHORT, request(), KEY));
    }

    @Test
    @DisplayName("HU91 seguridad (#8459): ni el pedido ni la respuesta del Tema 07 van al log, tampoco ante un error ni con criterios (D24)")
    void theLogNeverCarriesTheTexts(final CapturedOutput output) {
        llm.set(exchange -> respond(exchange, HttpStatus.OK, SUGGESTION));
        port.suggest(ORGANIZATION, COHORT, request(), KEY);
        llm.set(exchange -> respond(exchange, HttpStatus.BAD_REQUEST,
                "{\"error\":\"validation_error\",\"violations\":[\"Que una transaccion no ve a otra\"]}"));
        port.suggest(ORGANIZATION, COHORT, request(), KEY);
        // D24: tampoco los criterios del docente.
        port.suggest(ORGANIZATION, COHORT, new OpenAnswerCorrectionRequest("Que garantiza el aislamiento?",
                "Que una transaccion no ve a otra", null, null, null, null, List.of(new OpenAnswerCorrectionRequest.Criterion(
                        "aislamiento", "Criterio secreto", "Descripcion secreta del docente", new BigDecimal("100"))), null, null, null, null), KEY);

        assertTrue(output.getAll().contains("rechazo el pedido de sugerencia con 400"), output.getAll());
        for (final String secret : List.of("Que una transaccion no ve a otra", "Que garantiza el aislamiento",
                "efectos intermedios", "concurrentes", "token-1", COHORT.toString(), "Criterio secreto",
                "Descripcion secreta del docente")) {
            assertTrue(!output.getAll().contains(secret), "el log no lleva: " + secret);
        }
    }

    @Test
    @DisplayName("HU91 #8455: las series de la metrica existen en cero antes del primer pedido")
    void metricSeriesStartAtZero() {
        for (final LlmCorrectionPort.Failure failure : LlmCorrectionPort.Failure.values()) {
            assertEquals(0.0, outcome(failure.tag()), failure.tag());
        }
        assertEquals(0.0, outcome(LlmCorrectionClient.SUGGESTED_TAG));
        assertEquals(0.0, outcome(LlmCorrectionClient.IN_PROGRESS_TAG));
    }

    private void assertFailure(final LlmCorrectionPort.Failure expected, final LlmCorrectionPort.Outcome outcome) {
        assertEquals(expected, assertInstanceOf(LlmCorrectionPort.Unavailable.class, outcome).failure());
        assertTrue(outcome(expected.tag()) >= 1.0, "la falla se cuenta en la metrica");
    }

    private double outcome(final String tag) {
        return registry.get(LlmCorrectionClient.REQUESTS_METRIC).tag(LlmCorrectionClient.OUTCOME_TAG, tag).counter().count();
    }

    private static OpenAnswerCorrectionRequest request() {
        return new OpenAnswerCorrectionRequest("Que garantiza el aislamiento?", "Que una transaccion no ve a otra",
                "Las transacciones concurrentes no ven los efectos intermedios",
                null, null, new OpenAnswerCorrectionRequest.Origin(GENERATION, 3), null, null, null, null, null);
    }

    private static Set<String> names(final JsonNode node) {
        return new HashSet<>(node.propertyNames());
    }

    private static void respond(final HttpExchange exchange, final HttpStatus status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, "application/json");
        exchange.sendResponseHeaders(status.value(), bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
