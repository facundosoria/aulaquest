package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.CallerDeniedException;
import ar.edu.utn.frc.tup.p4.security.DispatchSignatureValidator;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import io.micrometer.core.instrument.MeterRegistry;
import ar.edu.utn.frc.tup.p4.services.GradingService;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for {@link EvaluationController} (HU16).
 *
 * <p>Uses {@code @SpringBootTest} with an H2 in-memory database (profile {@code test},
 * activated by Surefire in the pom). The security filter chain is included automatically
 * via {@code .apply(springSecurity())}. The
 * {@link ar.edu.utn.frc.tup.p4.security.DispatchSignatureValidatorStub} is active in the
 * test profile, so any non-blank signature header is accepted.</p>
 *
 * <p>Tests are named after the acceptance criteria they cover.</p>
 */
@SpringBootTest
class EvaluationControllerTest {

    /** Base path of the controller. */
    private static final String BASE_URL = "/api/theoretical-challenge/evaluations?organization_id="
            + TestOrganizations.PRIMARY;

    /** Stub signature value accepted by the test-profile validator. */
    private static final String VALID_STUB_SIGNATURE = "valid-stub-signature";
    private static final String DISPATCHER = "engine-challenge-service";
    private static final String DISPATCH_SCOPES = "MS,theoretical-challenge.correction.request";

    /** Total points for the default content entity used in tests. */
    private static final BigDecimal DEFAULT_POINTS = BigDecimal.valueOf(10);

    /** Timeout in seconds for concurrent futures in tests. */
    private static final int CONCURRENT_TIMEOUT_SECONDS = 5;

    /** ObjectMapper used to build JSON request bodies. */
    @Autowired
    private ObjectMapper objectMapper;

    /** Spring application context. */
    @Autowired
    private WebApplicationContext webApplicationContext;

    /** Repository for evaluation records. */
    @Autowired
    private EvaluationRepository evaluationRepository;

    /** Repository for draft attempt records. */
    @Autowired
    private DraftAttemptRepository draftAttemptRepository;

    /** Repository for composed contents (HU14). */
    @Autowired
    private ContentRepository contentRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** Spy del corrector de entregas, para provocar el fallo de HU41-CA3; el resto de los tests usa el real. */
    @MockitoSpyBean
    private GradingService gradingService;

    /** HU107: spy del servicio, para afirmar que un llamador rechazado no lo alcanza. */
    @MockitoSpyBean
    private EvaluationService evaluationService;

    /** MockMvc built with Spring Security filter chain. */
    private MockMvc mockMvc;

    /** Default content ID seeded before each test. */
    private UUID defaultContentId;

    /**
     * Rebuilds MockMvc with springSecurity() and seeds clean database state before each test.
     */
    @Autowired
    private MeterRegistry metrics;

    @BeforeEach
    void setUpMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        jdbc.update("DELETE FROM teoricos.evaluation_item");
        jdbc.update("DELETE FROM teoricos.evaluation");
        jdbc.update("DELETE FROM teoricos.draft_attempt");
        jdbc.update("DELETE FROM teoricos.content_items");
        jdbc.update("DELETE FROM teoricos.contents");

        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "profesor-1", Instant.now());
        content.setTotalPoints(DEFAULT_POINTS);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        contentRepository.save(content);
        defaultContentId = content.getId();
    }

    /**
     * Rejects request without gateway identity headers with 401 Unauthorized (Spring Security filter).
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_unauthenticatedRequest_returns401() throws Exception {
        final String body = buildBody(UUID.randomUUID());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Rejects request when caller is a user instead of a service with 403 Forbidden (PreAuthorize hasRole('MS')).
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_userPrincipal_returns403() throws Exception {
        final String body = buildBody(UUID.randomUUID());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "6ae1b29d-4800-54db-a114-c3e9e70cd1f5")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isForbidden());
    }

    /**
     * HU16-CA1: a valid dispatch from motor-desafios with a signed header returns
     * 202 and an evaluationId in the response body.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_validRequest_returns202WithEvaluationId() throws Exception {
        final String body = buildBody(UUID.randomUUID());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.evaluation_id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("NO_ANSWERS"))
                .andExpect(jsonPath("$.correction").value("IMMEDIATE"));
    }

    /**
     * HU16-CA2: sending the same dispatch twice sequentially returns the same evaluationId.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_sameDeliveryIdTwice_returnsSameEvaluationId() throws Exception {
        final UUID deliveryId = UUID.randomUUID();
        final String body = buildBody(deliveryId);

        final String firstResponse = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        final String secondResponse = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        final String firstId = objectMapper.readTree(firstResponse).get("evaluation_id").asText();
        final String secondId = objectMapper.readTree(secondResponse).get("evaluation_id").asText();
        assertThat(firstId).isEqualTo(secondId);
    }

    /**
     * HU16-CA2: when two dispatch requests arrive concurrently for the same deliveryId,
     * both return 202 Accepted and the exact same evaluationId without 500 error.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_concurrentSameDeliveryId_bothReturn202AndSameId() throws Exception {
        final UUID deliveryId = UUID.randomUUID();
        final String body = buildBody(deliveryId);

        final Callable<String> task = () -> mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final Future<String> future1 = executor.submit(task);
            final Future<String> future2 = executor.submit(task);

            final String res1 = future1.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            final String res2 = future2.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            final String id1 = objectMapper.readTree(res1).get("evaluation_id").asText();
            final String id2 = objectMapper.readTree(res2).get("evaluation_id").asText();
            assertThat(id1).isEqualTo(id2);
        } finally {
            executor.shutdown();
        }
    }

    /**
     * HU16-CA3: a request without the X-Firma-Despacho header must be rejected with 403.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_missingSignatureHeader_returns403() throws Exception {
        final double before = metrics.counter("teoricos.access.denied", "reason", "caller").count();
        final String body = buildBody(UUID.randomUUID());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES))
                .andExpect(status().isForbidden());
        assertThat(metrics.counter("teoricos.access.denied", "reason", "caller").count()).isEqualTo(before + 1);
    }

    /**
     * HU16-CA4: a request whose X-Service-Id is not the engine must be rejected with 403,
     * even when the signature header is present and non-blank.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_wrongServiceId_returns403() throws Exception {
        final double before = metrics.counter("teoricos.access.denied", "reason", "caller").count();
        final String body = buildBody(UUID.randomUUID());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "otro-servicio")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isForbidden());
        assertThat(metrics.counter("teoricos.access.denied", "reason", "caller").count()).isEqualTo(before + 1);
    }

    /**
     * The engine itself is rejected without the scope we offer for this
     * operation: the id says who calls, the scope says what it may do.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_engineWithoutTheDispatchScope_returns403() throws Exception {
        final double before = metrics.counter("teoricos.access.denied", "reason", "permission").count();
        final String body = buildBody(UUID.randomUUID());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isForbidden());
        assertThat(metrics.counter("teoricos.access.denied", "reason", "permission").count()).isEqualTo(before + 1);
    }

    /**
     * HU16-CA5: when no draft exists for the delivery, the dispatch still returns 202
     * with NO_ANSWERS status and IMMEDIATE correction indicator (CI-40, CI-73).
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_noDraftExists_returns202WithNoDraftCorrection() throws Exception {
        final String body = buildBody(UUID.randomUUID());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("NO_ANSWERS"))
                .andExpect(jsonPath("$.correction").value("IMMEDIATE"));
    }

    /**
     * Verifies that when a draft exists, closing it marks the draft as closed
     * and sets status to FINAL.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_draftExists_closesDraftAndReturnsFinalStatus() throws Exception {
        final UUID deliveryId = UUID.randomUUID();
        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(defaultContentId)
                .answers("{\"question1\": \"option_a\"}")
                .closed(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        draftAttemptRepository.save(draft);

        final String body = buildBody(deliveryId);

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("FINAL"))
                .andExpect(jsonPath("$.correction").value("IMMEDIATE"));

        final DraftAttemptEntity updatedDraft = draftAttemptRepository.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(updatedDraft.isClosed()).isTrue();
    }

    /**
     * Point 5: when the contentId in the binding does not exist, returns 404 NOT_FOUND.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_unknownContent_returns404() throws Exception {
        final String body = buildBody(UUID.randomUUID(), UUID.randomUUID(), 1);

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isNotFound());
    }

    /**
     * Verifies that attemptNumber is optional (G09 resolves attempt from deliveryId).
     * When attemptNumber is missing from payload, returns 202 Accepted.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_whenAttemptNumberMissing_returns202() throws Exception {
        final String body = buildBody(UUID.randomUUID(), defaultContentId, null);

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.evaluation_id").isNotEmpty());
    }

    /**
     * HU41-CA3 / BDD 4 (#3093): si la correccion falla porque una pregunta no tiene
     * {@code Corrector}, G09 recibe el 500 con la forma {@code ErrorApi} que documenta
     * este endpoint (con {@code message}), y no el body por defecto de Spring. Ademas,
     * la transaccion real hace rollback: no queda evaluacion y el borrador sigue abierto.
     *
     * <p>El {@code GradingService} es un spy que tira la misma excepcion que tira
     * {@code correctorFor()}: con el contexto real de Spring estan todos los
     * correctores, asi que no se puede provocar el faltante de verdad. Que
     * {@code grade()} la tire de verdad lo prueba {@code GradingServiceUnregisteredTypeTest}.</p>
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    void dispatch_ca3GradingFailsForAnUnregisteredType_returns500ErrorApiAndSavesNothing() throws Exception {
        final UUID deliveryId = UUID.randomUUID();
        draftAttemptRepository.save(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(defaultContentId)
                .answers("[{\"item_version_id\":2,\"response\":{\"value\":true}}]")
                .closed(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());
        doThrow(new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                "No hay un Corrector registrado para el tipo SHORT_ANSWER (itemVersionId=2)"))
                .when(gradingService).grade(any(), any(), any(), any());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildBody(deliveryId))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, DISPATCHER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").value(containsString("SHORT_ANSWER")));

        assertThat(evaluationRepository.findByDeliveryId(deliveryId)).isEmpty();
        assertThat(draftAttemptRepository.findByDeliveryId(deliveryId).orElseThrow().isClosed()).isFalse();
    }

    /**
     * HU107-CA1 (BDD 3): un principal de servicio sin {@code X-Service-Id} no tiene identidad y el filtro lo
     * rechaza con 401 antes de llegar al servicio.
     *
     * @throws Exception if mockMvc fails
     */
    @Test
    @DisplayName("HU107-CA1 · Escenario 3 · un servicio sin X-Service-Id recibe 401 y el servicio no se invoca")
    void dispatch_serviceWithoutServiceId_returns401AndNeverReachesTheService() throws Exception {
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildBody(UUID.randomUUID()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_SCOPES, DISPATCH_SCOPES)
                        .header("X-Firma-Despacho", VALID_STUB_SIGNATURE))
                .andExpect(status().isUnauthorized());

        verify(evaluationService, never()).dispatch(any());
    }

    /**
     * HU107-CA1 (BDD 3): el controller mismo rechaza un {@code serviceId} nulo (la guarda no depende solo del filtro).
     */
    @Test
    @DisplayName("HU107-CA1 · Escenario 3 · dispatch con serviceId nulo lanza CallerDeniedException 403 sin invocar nada")
    void dispatch_nullServiceId_throwsCallerDeniedWithoutTouchingCollaborators() {
        final EvaluationService service = mock(EvaluationService.class);
        final DispatchSignatureValidator validator = mock(DispatchSignatureValidator.class);
        final EvaluationController controller = new EvaluationController(service, mock(OrganizationGuard.class),
                validator, mock(JsonMapper.class));
        ReflectionTestUtils.setField(controller, "dispatcherServiceId", DISPATCHER);

        assertThatThrownBy(() -> controller.dispatch(null, VALID_STUB_SIGNATURE, null, null, null))
                .isInstanceOf(CallerDeniedException.class)
                .hasMessageContaining("el servicio no esta autorizado a despachar cierres")
                .extracting(ex -> ((CallerDeniedException) ex).getStatusCode().value())
                .isEqualTo(HttpStatus.FORBIDDEN.value());
        verifyNoInteractions(service, validator);
    }

    /**
     * Builds a JSON request body for the given delivery ID using default content and attempt 1.
     *
     * @param deliveryId the delivery UUID
     * @return JSON string
     * @throws Exception if serialization fails
     */
    private String buildBody(final UUID deliveryId) throws Exception {
        return buildBody(deliveryId, defaultContentId, 1);
    }

    /**
     * Builds a JSON request body with explicit delivery ID, content ID and optional attempt number.
     *
     * @param deliveryId the delivery UUID
     * @param contentId  the content UUID
     * @param attempt    the attempt number (nullable)
     * @return JSON string
     * @throws Exception if serialization fails
     */
    private String buildBody(final UUID deliveryId, final UUID contentId, final Integer attempt) throws Exception {
        final Map<String, Object> binding = Map.of(
                "content_id", contentId.toString(),
                "version", 1
        );
        final Map<String, Object> body = new HashMap<>();
        body.put("delivery_id", deliveryId.toString());
        body.put("content_binding", binding);
        if (attempt != null) {
            body.put("attempt_number", attempt);
        }
        return objectMapper.writeValueAsString(body);
    }

}
