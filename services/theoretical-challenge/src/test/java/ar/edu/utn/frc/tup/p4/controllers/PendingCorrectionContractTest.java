package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.ManualGradingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HU30-CA2 y escenario 2 - La correccion pendiente, de punta a punta por HTTP.
 *
 * <p>El escenario dice: "dado un desarrollador de otro grupo que consulta el contrato de un intento con
 * correccion pendiente, cuando lee la respuesta documentada, entonces ve que PENDIENTE con nota null es
 * una respuesta normal". {@code PublishedContractTest} revisa que el contrato lo diga; este test revisa
 * que sea verdad: entrega un cuestionario diferido con una pregunta abierta, lee lo que ve el alumno y lo
 * que ve el motor, y valida cada valor contra el tipo que declara el contrato publicado.</p>
 *
 * <p>Es lo que habria fallado antes de la HU: el servicio ya respondia {@code grade: null}, pero el
 * contrato declaraba {@code grade} como {@code number}, asi que la respuesta real no cumplia el
 * contrato.</p>
 */
@SpringBootTest
@Transactional
class PendingCorrectionContractTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String DOCS = BASE + "/public/v3/api-docs";
    private static final String TEACHER = "profesor-hu30";
    private static final String STUDENT = "16311f39-56a2-59cd-bbf3-d12e00032c42";
    private static final BigDecimal QUESTION_POINTS = new BigDecimal("50.00");

    /** Del tipo JSON de un valor al nombre de tipo de JSON Schema. */
    private static final Map<String, String> SCHEMA_TYPES = Map.of(
            "NULL", "null", "NUMBER", "number", "STRING", "string", "BOOLEAN", "boolean",
            "ARRAY", "array", "OBJECT", "object");

    @Autowired private WebApplicationContext context;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ManualGradingService manual;

    @Value("${app.correction.dispatcher-service-id}")
    private String engine;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;
    private JsonNode schemas;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        schemas = read(mvc.perform(get(DOCS)).andReturn()).path("components").path("schemas");
    }

    @Test
    @DisplayName("HU30-CA2 escenario 2: el alumno recibe 200 con UNDER_REVIEW y grade null, que cumple el contrato")
    void hu30Ca2ThePendingResultIsANormalResponseThatFitsTheContract() throws Exception {
        final UUID attempt = submittedDeferredAttempt();

        final MvcResult response = mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result"))).andReturn();
        final JsonNode result = read(response);

        assertThat(response.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.path("status").asString("")).isEqualTo("UNDER_REVIEW");
        assertThat(result.path("grade").isNull()).as("grade viaja como null, no se omite").isTrue();
        assertThat(result.path("submitted").asBoolean()).isTrue();
        assertFitsTheContract("AttemptResultResponse", result);
    }

    @Test
    @DisplayName("HU30-CA2 · HU74: mientras espera al profesor el alumno no recibe el puntaje de ninguna pregunta")
    void hu30Ca2NoQuestionScoreWhileWaitingForTheTeacher() throws Exception {
        final UUID attempt = submittedDeferredAttempt();

        final JsonNode result = read(mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result"))).andReturn());

        // HU74: el detalle por pregunta sale solo con el intento aprobado; antes de la nota final viaja vacio.
        assertThat(result.path("items").isArray()).isTrue();
        assertThat(result.path("items").size()).isZero();
        assertFitsTheContract("AttemptResultResponse", result);
    }

    @Test
    @DisplayName("HU30-CA2: el motor recibe 404 'el intento no tiene nota' con ErrorApi mientras esta pendiente")
    void hu30Ca2TheEngineGetsTheDocumentedNotFoundWhilePending() throws Exception {
        final UUID attempt = submittedDeferredAttempt();

        final MvcResult response = mvc.perform(asEngine(get(BASE + "/attempts/" + attempt + "/correction"))).andReturn();
        final JsonNode body = read(response);

        assertThat(response.getResponse().getStatus()).isEqualTo(404);
        assertThat(body.path("message").asString("")).isEqualTo("el intento no tiene nota");
        assertThat(new TreeSet<>(body.propertyNames())).containsExactlyInAnyOrder("type", "title", "status", "detail", "instance",
                "code", "params", "errors", "timestamp", "error", "message");
        assertThat(body.path("code").asString("")).isEqualTo("NOT_FOUND");
    }

    @Test
    @DisplayName("HU30-CA2: el null es transitorio; cuando el profesor corrige, el mismo intento pasa a GRADED con nota")
    void hu30Ca2TheNullGradeEndsWhenTheTeacherGrades() throws Exception {
        final UUID attempt = submittedDeferredAttempt();
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final EvaluationItemEntity pending = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> item.getPointsObtained() == null).findFirst().orElseThrow();

        manual.recordScore(evaluation.getId(), pending.getContentItemId(), new BigDecimal("25.00"));

        final JsonNode result = read(mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result"))).andReturn());
        assertThat(result.path("status").asString("")).isEqualTo("GRADED");
        assertThat(result.path("grade").decimalValue()).isEqualByComparingTo("75.00");
        assertFitsTheContract("AttemptResultResponse", result);
        final MvcResult correction = mvc.perform(asEngine(get(BASE + "/attempts/" + attempt + "/correction"))).andReturn();
        assertThat(correction.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(correction).path("quality").decimalValue()).isEqualByComparingTo("75.00");
    }

    @Test
    @DisplayName("HU30-CA2: un intento abierto tambien trae grade, correction y submitted_at en null, como dice el contrato")
    void hu30Ca2AnOpenAttemptAlsoFitsTheContract() throws Exception {
        final UUID attempt = deferredAttempt();

        final JsonNode result = read(mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result"))).andReturn());

        assertThat(result.path("status").asString("")).isEqualTo("OPEN");
        assertThat(result.path("grade").isNull()).isTrue();
        assertThat(result.path("correction").isNull()).isTrue();
        assertThat(result.path("submitted_at").isNull()).isTrue();
        assertFitsTheContract("AttemptResultResponse", result);
    }

    // ---------------------------------------------------------------- apoyo

    /**
     * Cada propiedad de la respuesta tiene que tener un tipo que el contrato acepte.
     *
     * <p>No es un validador completo de JSON Schema: revisa el tipo de primer nivel de cada propiedad, que
     * es lo que hacia que la respuesta pendiente no cumpliera el contrato. Las propiedades que son
     * referencias a otro esquema o enums sin tipo se saltean.</p>
     */
    private void assertFitsTheContract(final String schema, final JsonNode value) {
        final JsonNode properties = schemas.path(schema).path("properties");
        assertThat(properties.isMissingNode()).as("el contrato no tiene el esquema " + schema).isFalse();
        value.properties().forEach(field -> {
            final JsonNode declared = properties.path(field.getKey());
            assertThat(declared.isMissingNode()).as(schema + "." + field.getKey() + " no esta en el contrato").isFalse();
            final Set<String> accepted = typesOf(declared);
            if (!accepted.isEmpty()) {
                final String actual = SCHEMA_TYPES.get(field.getValue().getNodeType().name());
                final boolean integerAsNumber = "number".equals(actual) && accepted.contains("integer");
                assertThat(accepted.contains(actual) || integerAsNumber)
                        .as(schema + "." + field.getKey() + " vale " + field.getValue() + " y el contrato acepta " + accepted)
                        .isTrue();
            }
        });
    }

    private static Set<String> typesOf(final JsonNode declared) {
        final Set<String> types = new TreeSet<>();
        final JsonNode type = declared.path("type");
        if (type.isArray()) {
            type.forEach(value -> types.add(value.asString("")));
        } else if (!type.isMissingNode()) {
            types.add(type.asString(""));
        }
        return types;
    }

    private JsonNode read(final MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** Lo entrega por HTTP, como lo haria el alumno: queda PENDING porque hay una pregunta abierta. */
    private UUID submittedDeferredAttempt() throws Exception {
        final UUID attempt = deferredAttempt();
        final int status = mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit"))
                .contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse().getStatus();
        assertThat(status).as("la entrega").isEqualTo(200);
        return attempt;
    }

    /** Un cuestionario diferido con una pregunta verdadero o falso bien respondida y una abierta. */
    private UUID deferredAttempt() {
        final Instant now = Instant.now();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, now);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        final ItemEntity closed = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        closed.addVersion("HTTP usa el puerto 80", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final var closedVersion = items.saveAndFlush(closed).getLatestVersion();
        final ItemEntity open = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        open.addVersion("Explica que es un puerto", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}", now);
        final var openVersion = items.saveAndFlush(open).getLatestVersion();
        content.addItem(closedVersion, 1, QUESTION_POINTS);
        content.addItem(openVersion, 2, QUESTION_POINTS);
        contents.saveAndFlush(content);
        final UUID attempt = UUID.randomUUID();
        final String answers = "[{\"item_version_id\":" + closedVersion.getId() + ",\"response\":{\"value\":true}},"
                + "{\"item_version_id\":" + openVersion.getId() + ",\"response\":{\"value\":\"Un numero de servicio\"}}]";
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attempt).contentId(content.getId())
                .studentId(STUDENT).answers(answers).closed(false).createdAt(now).updatedAt(now).build());
        return attempt;
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }

    private MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return TestOrganizations.withPrimaryScope(request.header(IdentityHeaders.PRINCIPAL_TYPE,
                IdentityHeaders.PRINCIPAL_TYPE_SERVICE).header(IdentityHeaders.SERVICE_ID, engine)
                .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST));
    }
}
