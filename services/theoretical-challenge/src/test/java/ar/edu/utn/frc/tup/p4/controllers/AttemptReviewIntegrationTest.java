package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CalculatedDrawService;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.ManualGradingService;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HU74 (tarea #8195) - {@code GET /attempts/{id}/review}, de punta a punta por HTTP sobre H2.
 *
 * <p>Cubre: cada tipo de pregunta con su estado, el CLOZE por hueco, la pregunta penalizada, la que se dejo
 * sin responder, la corregida por un profesor, la clave que no sale mientras algo espera al profesor ni en
 * una abierta, el intento sin entregar, la autorizacion en los dos sentidos y el borrador que sigue legible
 * despues de entregar.</p>
 */
@SpringBootTest
@Transactional
class AttemptReviewIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String TEACHER = "faf8060a-f223-585a-8e20-7ca9f96d92d4";
    private static final String STUDENT = "9d11e609-b9ae-5d9f-854b-11238e03ae68";
    private static final String OTHER_STUDENT = "268fe509-e1c5-5ce2-9c60-aee558214a54";
    private static final String ENGINE = "engine-challenge-service";
    private static final String PENALTY = "{\"correct_value\":true,\"scoring\":{\"floor\":-100}}";
    private static final String CLOZE_KEY = "{\"total_points\":100,\"blanks\":["
            + "{\"type\":\"MULTIPLE_CHOICE\",\"points\":60,\"criterion\":{\"correct_index\":1}},"
            + "{\"type\":\"TRUE_FALSE\",\"points\":40,\"criterion\":{\"correct_value\":true}}]}";
    private static final BigDecimal EIGHTH = new BigDecimal("12.50");

    @Autowired private WebApplicationContext context;
    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ManualGradingService manual;
    @Autowired private CalculatedDrawService draws;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private GradeRectificationRepository rectifications;
    @Autowired private IntegrityFlagRepository flags;
    @Autowired private ManualCorrectionRepository manualCorrections;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("HU74 #8195: la revision usa la version de correccion si se reordenan opciones despues de abrir")
    void reviewPairsTheGradingKeyWithTheTranslatedResponseAndVersion() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"Java\",\"Go\"],\"option_ids\":[\"java\",\"go\"]}",
                "{\"correct_index\":0}")), new BigDecimal("100.00"));
        final Long seenVersionId = attempt.versions().get(0);
        save(attempt, "[" + answer(seenVersionId, "{\"selected_index\":0}") + "]");

        final Long copiedItemId = jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?",
                Long.class, seenVersionId);
        final ItemEntity copied = items.findById(copiedItemId).orElseThrow();
        copied.addVersion("Pregunta MULTIPLE_CHOICE", ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"Go\",\"Java\"],\"option_ids\":[\"go\",\"java\"]}",
                "{\"correct_index\":1}", Instant.now());
        items.saveAndFlush(copied);
        submit(attempt).andExpectStatus(200);

        final JsonNode question = review(attempt.id(), STUDENT, "STUDENT").json().path("questions").get(0);

        assertThat(question.path("student_response").path("selected_index").asInt()).isZero();
        assertThat(question.path("grading_item_version_id").asLong()).isGreaterThan(seenVersionId);
        assertThat(question.path("grading_payload").path("options").get(0).asString()).isEqualTo("Go");
        assertThat(question.path("grading_response").path("selected_index").asInt()).isEqualTo(1);
        assertThat(question.path("correct_answer").path("correct_index").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU74 #8195: cada tipo trae su respuesta, su puntaje y su estado; con el intento corregido sale la clave")
    void everyTypeShowsAnswerPointsAndOutcomeOnceGraded() throws Exception {
        final List<Long> bank = new ArrayList<>();
        bank.add(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}"));
        bank.add(item(ItemType.TRUE_FALSE, "{}", PENALTY));
        bank.add(item(ItemType.SHORT_ANSWER, "{}", "{\"answers\":[\"Java\"]}"));
        bank.add(item(ItemType.NUMERIC, "{}", "{\"expected_value\":42,\"tolerance\":0.5}"));
        bank.add(item(ItemType.ORDERING, "{}", "{\"order\":[\"A\",\"B\"]}"));
        bank.add(item(ItemType.MATCHING, "{}",
                "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"}]}"));
        bank.add(item(ItemType.MISSING_WORD, "{}", "{\"gaps\":[{\"correct_index\":0},{\"correct_index\":1}]}"));
        bank.add(item(ItemType.CLOZE, "{}", CLOZE_KEY));
        final Opened attempt = open(bank, EIGHTH);
        final List<Long> v = attempt.versions();
        save(attempt, "[" + answer(v.get(0), "{\"value\":true}") + "," + answer(v.get(1), "{\"value\":false}") + ","
                + answer(v.get(2), "{\"answer\":\"Python\"}") + ","
                + answer(v.get(4), "{\"order\":[\"A\",\"B\"]}") + ","
                + answer(v.get(5), "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"c\"}]}") + ","
                + answer(v.get(6), "{\"selected_indexes\":[0,1]}") + ","
                + answer(v.get(7), "{\"blanks\":[{\"index\":0,\"response\":{\"selected_index\":1}},"
                + "{\"index\":1,\"response\":{\"value\":false}}]}") + "]");
        submit(attempt).andExpectStatus(200);

        final JsonNode review = review(attempt.id(), STUDENT, "STUDENT").json();

        assertThat(review.path("status").asString("")).isEqualTo("GRADED");
        assertThat(review.path("answers_revealed").asBoolean()).isTrue();
        assertThat(review.path("grade_scale").asInt()).isEqualTo(100);
        final JsonNode q = review.path("questions");
        assertThat(q.size()).isEqualTo(8);
        assertQuestion(q.get(0), "TRUE_FALSE", "CORRECT", "12.50");
        assertThat(q.get(0).path("student_response").path("value").asBoolean()).isTrue();
        assertThat(q.get(0).path("correct_answer").path("correct_value").asBoolean()).isTrue();
        assertQuestion(q.get(1), "TRUE_FALSE", "PENALIZED", "-12.50");
        assertQuestion(q.get(2), "SHORT_ANSWER", "INCORRECT", "0.00");
        assertThat(q.get(2).path("correct_answer").path("answers").get(0).asString("")).isEqualTo("Java");
        assertQuestion(q.get(3), "NUMERIC", "INCORRECT", "0.00");
        assertThat(q.get(3).path("answered").asBoolean()).as("la dejo sin responder").isFalse();
        assertThat(q.get(3).path("student_response").isNull()).isTrue();
        assertQuestion(q.get(4), "ORDERING", "CORRECT", "12.50");
        assertQuestion(q.get(5), "MATCHING", "PARTIAL", "6.25");
        assertQuestion(q.get(6), "MISSING_WORD", "CORRECT", "12.50");
        assertQuestion(q.get(7), "CLOZE", "PARTIAL", "7.50");
        assertThat(q.get(0).path("blanks").isMissingNode() || q.get(0).path("blanks").isNull()).isTrue();
    }

    @Test
    @DisplayName("HU74 #8195: un CLOZE trae el resultado por hueco, en la escala de la pregunta")
    void clozeShowsEachBlankWithItsPoints() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.CLOZE, "{}", CLOZE_KEY)), new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"blanks\":[{\"index\":0,\"response\":"
                + "{\"selected_index\":1}},{\"index\":1,\"response\":{\"value\":false}}]}") + "]");
        submit(attempt).andExpectStatus(200);

        final JsonNode question = review(attempt.id(), STUDENT, "STUDENT").json().path("questions").get(0);

        final JsonNode blanks = question.path("blanks");
        assertThat(blanks.size()).isEqualTo(2);
        assertThat(blanks.get(0).path("index").asInt()).isZero();
        assertThat(blanks.get(0).path("correct").asBoolean()).isTrue();
        assertThat(blanks.get(0).path("points").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(blanks.get(0).path("points_possible").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(blanks.get(1).path("index").asInt()).isEqualTo(1);
        assertThat(blanks.get(1).path("correct").asBoolean()).isFalse();
        assertThat(blanks.get(1).path("points").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(blanks.get(1).path("points_possible").decimalValue()).isEqualByComparingTo("40.00");
        assertThat(question.path("points_obtained").decimalValue()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("HU74 #8195: una calculada muestra el enunciado con sus valores y el resultado esperado")
    void calculatedShowsItsDrawAndExpectedValue() throws Exception {
        final Long calculated = item(ItemType.CALCULATED, "Area de base {b} y altura {h}",
                "{\"variables\":[{\"name\":\"b\",\"min\":1,\"max\":9,\"type\":\"INTEGER\"},"
                        + "{\"name\":\"h\",\"min\":1,\"max\":9,\"type\":\"INTEGER\"}]}",
                "{\"formula\":\"b * h\",\"tolerance\":0}");
        final Opened attempt = open(List.of(calculated), new BigDecimal("100.00"));
        final Long version = attempt.versions().get(0);
        final CalculatedDrawResult draw = draws.find(attempt.id(), version).orElseThrow();
        final BigDecimal b = draw.variableValues().get("b");
        final BigDecimal h = draw.variableValues().get("h");
        save(attempt, "[" + answer(version, "{\"value\":" + b.multiply(h).toPlainString() + "}") + "]");
        submit(attempt).andExpectStatus(200);

        final JsonNode question = review(attempt.id(), STUDENT, "STUDENT").json().path("questions").get(0);

        assertThat(question.path("statement").asString("")).isEqualTo("Area de base " + b.toPlainString()
                + " y altura " + h.toPlainString());
        assertThat(question.path("outcome").asString("")).isEqualTo("CORRECT");
        assertThat(question.path("correct_answer").path("expected_value").decimalValue())
                .isEqualByComparingTo(b.multiply(h));
        assertThat(question.path("correct_answer").path("values").path("b").decimalValue()).isEqualByComparingTo(b);
    }

    @Test
    @DisplayName("HU74 #8195: con una abierta pendiente no sale ninguna clave; al corregirla sale, salvo la de la abierta")
    void noKeyWhileAnOpenQuestionWaitsForTheTeacher() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}"),
                item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}")), new BigDecimal("50.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + ","
                + answer(attempt.versions().get(1), "{\"value\":\"Un numero de servicio\"}") + "]");
        submit(attempt).andExpectStatus(200);

        final Reviewed pending = review(attempt.id(), STUDENT, "STUDENT");

        assertThat(pending.status()).isEqualTo(200);
        final JsonNode body = pending.json();
        assertThat(body.path("status").asString("")).isEqualTo("UNDER_REVIEW");
        assertThat(body.path("answers_revealed").asBoolean()).isFalse();
        assertThat(body.path("grade").isNull()).isTrue();
        assertThat(pending.raw()).doesNotContain("correct_value").doesNotContain("\"correct_answer\":{");
        // HU74: sin nota final no sale ni el puntaje parcial: la correccion espera el aprobado del Motor.
        assertThat(body.path("correction_visible").asBoolean()).isFalse();
        assertThat(body.path("questions").get(0).path("outcome").isNull()).isTrue();
        assertThat(body.path("questions").get(0).path("points_obtained").isNull()).isTrue();
        assertThat(body.path("questions").get(0).path("correct_answer").isNull()).isTrue();
        assertThat(body.path("questions").get(0).path("student_response").path("value").asBoolean()).isTrue();
        assertThat(body.path("questions").get(1).path("outcome").isNull()).isTrue();
        assertThat(body.path("questions").get(1).path("points_obtained").isNull()).isTrue();
        assertThat(body.path("questions").get(1).path("student_response").path("value").asString(""))
                .isEqualTo("Un numero de servicio");

        final var evaluation = evaluations.findByDeliveryId(attempt.id()).orElseThrow();
        final EvaluationItemEntity open = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(detail -> detail.getPointsObtained() == null).findFirst().orElseThrow();
        manual.recordScore(evaluation.getId(), open.getContentItemId(), new BigDecimal("25.00"));
        final JsonNode graded = review(attempt.id(), STUDENT, "STUDENT").json();

        assertThat(graded.path("status").asString("")).isEqualTo("GRADED");
        assertThat(graded.path("answers_revealed").asBoolean()).isTrue();
        assertThat(graded.path("questions").get(0).path("correct_answer").path("correct_value").asBoolean()).isTrue();
        assertQuestion(graded.path("questions").get(1), "OPEN_ANSWER", "PARTIAL", "25.00");
        assertThat(graded.path("questions").get(1).path("correct_answer").isNull())
                .as("el criterio de una abierta es del profesor").isTrue();
    }

    @Test
    @DisplayName("HU74 #8195: un intento sin entregar da 409 y no revela respuestas ni claves")
    void anUnsubmittedAttemptIsNotReviewable() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");

        final Reviewed response = review(attempt.id(), STUDENT, "STUDENT");

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.raw()).doesNotContain("correct_value").doesNotContain("questions");
    }

    @Test
    @DisplayName("HU74 #8195: entregado sin respuestas no revela claves y no muestra el cero interno")
    void aSubmissionWithoutAnswersRevealsNothing() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        submit(attempt).andExpectStatus(200);

        final Reviewed response = review(attempt.id(), STUDENT, "STUDENT");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().path("status").asString("")).isEqualTo("NO_ANSWERS");
        assertThat(response.json().path("answers_revealed").asBoolean()).isFalse();
        assertThat(response.json().path("questions").get(0).path("answered").asBoolean()).isFalse();
        assertThat(response.json().path("questions").get(0).path("points_obtained").isNull()).isTrue();
        assertThat(response.raw()).doesNotContain("correct_value");
    }

    @Test
    @DisplayName("HU74 #8195 (autorizacion): el dueno ve su revision; un alumno ajeno 403; inexistente 404")
    void onlyTheOwnerStudentCanReview() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);

        assertThat(review(attempt.id(), STUDENT, "STUDENT").status()).isEqualTo(200);
        final Reviewed stranger = review(attempt.id(), OTHER_STUDENT, "STUDENT");
        assertThat(stranger.status()).isEqualTo(403);
        assertThat(stranger.raw()).doesNotContain("correct_value").doesNotContain("questions");
        assertThat(review(UUID.randomUUID(), STUDENT, "STUDENT").status()).isEqualTo(404);
    }

    @Test
    @DisplayName("HU74 #8195 (autorizacion): un profesor, un servicio o un pedido sin identidad dan 403")
    void otherRolesAreDenied() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);

        assertThat(review(attempt.id(), STUDENT, "TEACHER").status()).isEqualTo(403);
        final MvcResult asEngine = mvc.perform(get(BASE + "/attempts/" + attempt.id() + "/review")
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, ENGINE)).andReturn();
        assertThat(asEngine.getResponse().getStatus()).isEqualTo(403);
        final MvcResult anonymous = mvc.perform(get(BASE + "/attempts/" + attempt.id() + "/review")).andReturn();
        assertThat(anonymous.getResponse().getStatus()).isIn(401, 403);
    }

    @Test
    @DisplayName("D22: el profesor autor ve respuestas, clave, nota efectiva, ajuste, historial y alerta de integridad")
    void teacherReviewIncludesGradeHistoryAndIntegrityFlag() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);
        final var evaluation = evaluations.findByDeliveryId(attempt.id()).orElseThrow();
        final BigDecimal previous = evaluation.getGrade();
        evaluation.setGrade(new BigDecimal("90.00"));
        evaluation.setGradeRevision(2);
        evaluations.saveAndFlush(evaluation);
        rectifications.saveAndFlush(GradeRectificationEntity.builder().id(UUID.randomUUID())
                .evaluationId(evaluation.getId()).gradeRevision(2).previousGrade(previous)
                .newGrade(new BigDecimal("90.00")).origin(RectificationOrigin.TOTAL_ADJUSTMENT)
                .reason("Ajuste docente").actorId(TEACHER).itemsSnapshot("[]")
                .rectifiedAt(Instant.now()).build());
        flags.saveAndFlush(new IntegrityFlagEntity(UUID.randomUUID(), attempt.id(), evaluation.getId(),
                attempt.versions().get(0), IntegrityFlagCode.STATEMENT_COPIED, "{\"seqs\":[1]}", Instant.now()));

        final Reviewed response = teacherReview(attempt.id(), TEACHER, "PROFESSOR");
        assertThat(response.status()).isEqualTo(200);
        final JsonNode body = response.json();
        assertThat(body.path("questions").get(0).path("student_response").path("value").asBoolean()).isTrue();
        assertThat(body.path("questions").get(0).path("correct_answer").path("correct_value").asBoolean()).isTrue();
        assertThat(body.path("effective_grade").decimalValue()).isEqualByComparingTo("90.00");
        assertThat(body.path("manually_adjusted").asBoolean()).isTrue();
        assertThat(body.path("rectifications").get(0).path("origin").asString()).isEqualTo("TOTAL_ADJUSTMENT");
        assertThat(body.path("integrity_flags").get(0).path("code").asString()).isEqualTo("STATEMENT_COPIED");
        assertThat(body.path("integrity_flags").get(0).path("evidence_seqs").get(0).asLong()).isEqualTo(1);
    }


    @Test
    @DisplayName("DOC-01 / D22: una nota rechazada o vencida por el Motor deja de ser efectiva")
    void discardedEngineGradesAreNotEffective() throws Exception {
        for (final boolean expired : new boolean[]{false, true}) {
            final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                    new BigDecimal("100.00"));
            save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
            submit(attempt).andExpectStatus(200);
            final var evaluation = evaluations.findByDeliveryId(attempt.id()).orElseThrow();
            if (expired) {
                evaluation.setEngineExpiredAt(Instant.now());
            } else {
                evaluation.setEngineRejectedAt(Instant.now());
            }
            evaluations.saveAndFlush(evaluation);
            final JsonNode body = teacherReview(attempt.id(), TEACHER, "PROFESSOR").json();
            assertThat(body.path("grade").isNull()).isTrue();
            assertThat(body.path("effective_grade").isNull()).isTrue();
        }
    }

    @Test
    @DisplayName("D22: alumno dueño y profesor ajeno no pueden leer la revision docente")
    void teacherReviewRejectsStudentAndForeignProfessor() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);

        assertThat(teacherReview(attempt.id(), STUDENT, "STUDENT").status()).isEqualTo(403);
        final Reviewed foreign = teacherReview(attempt.id(), "profesor-ajeno", "PROFESSOR");
        assertThat(foreign.status()).isEqualTo(403);
        assertThat(foreign.raw()).doesNotContain("correct_value").doesNotContain("questions");
        assertThat(teacherReview(UUID.randomUUID(), TEACHER, "PROFESSOR").status()).isEqualTo(404);
    }

    @Test
    @DisplayName("D22: el profesor ve la clave objetiva aun mientras la correccion manual esta pendiente")
    void teacherReviewRevealsKeyBeforeFinalGrade() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}"),
                item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}")),
                new BigDecimal("50.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + ","
                + answer(attempt.versions().get(1), "{\"value\":\"Explicacion\"}") + "]");
        submit(attempt).andExpectStatus(200);

        final JsonNode body = teacherReview(attempt.id(), TEACHER, "PROFESSOR").json();
        assertThat(body.path("status").asString()).isEqualTo("UNDER_REVIEW");
        assertThat(body.path("answers_revealed").asBoolean()).isTrue();
        assertThat(body.path("questions").get(0).path("correct_answer").path("correct_value").asBoolean()).isTrue();
        assertThat(body.path("questions").get(1).path("student_response").path("value").asString())
                .isEqualTo("Explicacion");
        assertThat(review(attempt.id(), STUDENT, "STUDENT").json().path("answers_revealed").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("HU74 #8195: tras entregar, el borrador sigue visible en student-view para la revision")
    void theDraftStaysVisibleAfterTheSubmission() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);

        final MvcResult view = mvc.perform(asStudent(get(BASE + "/attempts/" + attempt.id() + "/student-view"),
                STUDENT, "STUDENT")).andReturn();

        assertThat(view.getResponse().getStatus()).isEqualTo(200);
        final JsonNode draft = mapper.readTree(view.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("draft");
        assertThat(draft.path("answers").size()).isEqualTo(1);
        assertThat(draft.path("answers").get(0).path("response").path("value").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("D-H: la revision docente trae el correction_id solo de las preguntas corregidas a mano")
    void teacherReviewListsOnlyTheManualCorrections() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}"),
                item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}")), new BigDecimal("50.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + ","
                + answer(attempt.versions().get(1), "{\"value\":\"Explicacion\"}") + "]");
        submit(attempt).andExpectStatus(200);
        final var evaluation = evaluations.findByDeliveryId(attempt.id()).orElseThrow();
        final List<Long> openDetails = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(detail -> detail.getPointsObtained() == null).map(EvaluationItemEntity::getId).toList();
        final ManualCorrectionEntity correction = manualCorrections
                .findByEvaluationItemIdInAndDeletedAtIsNull(openDetails).get(0);

        final Reviewed response = teacherReview(attempt.id(), TEACHER, "PROFESSOR");

        assertThat(response.status()).isEqualTo(200);
        final JsonNode corrections = response.json().path("corrections");
        assertThat(corrections.size()).isEqualTo(1);
        assertThat(corrections.get(0).path("item_version_id").asLong()).isEqualTo(attempt.versions().get(1));
        assertThat(corrections.get(0).path("correction_id").asString("")).isEqualTo(correction.getId().toString());
    }

    @Test
    @DisplayName("D-H: un intento 100 % automatico trae corrections vacia y no tiene filas en la cola")
    void teacherReviewHasNoCorrectionsForAnAutomaticAttempt() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);

        final JsonNode body = teacherReview(attempt.id(), TEACHER, "PROFESSOR").json();

        assertThat(body.path("corrections").isArray()).isTrue();
        assertThat(body.path("corrections").size()).isZero();
    }

    @Test
    @DisplayName("D-H (autorizacion): el profesor dueno ajusta la nota de un intento automatico con 200; ajeno y alumno 403; inexistente 404")
    void adjustForAttemptIsAllowedOnlyToTheOwnerProfessor() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);

        final Reviewed owner = adjust(attempt.id(), TEACHER, "PROFESSOR", "{\"grade\":60}");
        assertThat(owner.status()).isEqualTo(200);
        assertThat(owner.json().path("grade").decimalValue()).isEqualByComparingTo("60");
        assertThat(owner.json().path("changed").asBoolean()).isTrue();

        assertThat(adjust(attempt.id(), "profesor-ajeno", "PROFESSOR", "{\"grade\":10}").status()).isEqualTo(403);
        assertThat(adjust(attempt.id(), STUDENT, "STUDENT", "{\"grade\":10}").status()).isEqualTo(403);
        assertThat(adjust(UUID.randomUUID(), TEACHER, "PROFESSOR", "{\"grade\":10}").status()).isEqualTo(404);
        assertThat(result(attempt.id(), STUDENT, "STUDENT").json().path("grade").decimalValue())
                .isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("D-H: review y result del alumno traen manually_adjusted solo tras un ajuste total, sin motivo ni profesor")
    void studentSeesOnlyTheManuallyAdjustedFlag() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);
        assertThat(review(attempt.id(), STUDENT, "STUDENT").json().path("manually_adjusted").asBoolean()).isFalse();
        assertThat(result(attempt.id(), STUDENT, "STUDENT").json().path("manually_adjusted").asBoolean()).isFalse();

        assertThat(adjust(attempt.id(), TEACHER, "PROFESSOR", "{\"grade\":60,\"reason\":\"Motivo secreto\"}").status())
                .isEqualTo(200);

        final Reviewed review = review(attempt.id(), STUDENT, "STUDENT");
        final Reviewed result = result(attempt.id(), STUDENT, "STUDENT");
        assertThat(review.json().path("manually_adjusted").asBoolean()).isTrue();
        assertThat(result.json().path("manually_adjusted").asBoolean()).isTrue();
        for (final Reviewed view : List.of(review, result)) {
            // Ni el motivo de una anulacion por integridad (annulment_reason) sale en la revision del alumno.
            assertThat(view.raw()).doesNotContain("Motivo secreto").doesNotContain("reason")
                    .doesNotContain(TEACHER);
        }
    }

    // ---------------------------------------------------------------- apoyo

    private static void assertQuestion(final JsonNode question, final String type, final String outcome,
                                       final String points) {
        assertThat(question.path("type").asString("")).isEqualTo(type);
        assertThat(question.path("outcome").asString("")).isEqualTo(outcome);
        assertThat(question.path("points_obtained").decimalValue()).isEqualByComparingTo(points);
    }

    private Long item(final ItemType type, final String payload, final String criterion) {
        return item(type, "Pregunta " + type, payload, criterion);
    }

    private Long item(final ItemType type, final String statement, final String payload, final String criterion) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion(statement, type, payload, criterion, now);
        return items.saveAndFlush(item).getLatestVersion().getId();
    }

    private static String answer(final Long version, final String response) {
        return "{\"item_version_id\":" + version + ",\"response\":" + response + "}";
    }

    /**
     * Compone los items, abre el intento como lo hace el motor y devuelve las versiones que ve el alumno
     * (las copias de HU50), en el orden del contenido. Los puntos se reparten parejo por pregunta.
     */
    private Opened open(final List<Long> bank, final BigDecimal pointsEach) throws Exception {
        final UUID challenge = UUID.randomUUID();
        final List<ContentItemRequest> requests = new ArrayList<>();
        for (int i = 0; i < bank.size(); i++) {
            requests.add(new ContentItemRequest(bank.get(i), i + 1, pointsEach));
        }
        final UUID content = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge, requests)).contentId();
        final UUID attempt = UUID.randomUUID();
        final int status = mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, ENGINE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"attempt_id\":\"" + attempt + "\",\"theoretical_challenge_id\":\"" + challenge
                        + "\",\"student_id\":\"" + STUDENT + "\",\"correction_deadline_hours\":72}"))
                .andReturn().getResponse().getStatus();
        assertThat(status).as("la apertura del intento").isEqualTo(201);
        final List<Long> versions = bank.stream().map(id -> ComposedCopies.versionIn(jdbc, content, id)).toList();
        return new Opened(attempt, versions);
    }

    private void save(final Opened attempt, final String answers) {
        final DraftAttemptEntity draft = drafts.findByDeliveryId(attempt.id()).orElseThrow();
        draft.saveAnswers(answers, Instant.now());
        drafts.saveAndFlush(draft);
    }

    private Submitted submit(final Opened attempt) throws Exception {
        return new Submitted(mvc.perform(asStudent(post(BASE + "/attempts/" + attempt.id() + "/submit"), STUDENT,
                "STUDENT")).andReturn().getResponse().getStatus());
    }

    private Reviewed review(final UUID attempt, final String user, final String role) throws Exception {
        final MvcResult result = mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/review"), user, role))
                .andReturn();
        final String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        return new Reviewed(result.getResponse().getStatus(), raw, mapper);
    }

    private Reviewed teacherReview(final UUID attempt, final String user, final String role) throws Exception {
        final MvcResult result = mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/teacher-review"), user, role))
                .andReturn();
        return new Reviewed(result.getResponse().getStatus(),
                result.getResponse().getContentAsString(StandardCharsets.UTF_8), mapper);
    }

    @Test
    @DisplayName("H-11 - la nota de rectificacion solo acepta numeros: texto da 400 y fuera de rango y decimales dan su mensaje")
    void adjustGradeRejectsTextAndSeparatesRangeFromDecimals() throws Exception {
        final Opened attempt = open(List.of(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}")),
                new BigDecimal("100.00"));
        save(attempt, "[" + answer(attempt.versions().get(0), "{\"value\":true}") + "]");
        submit(attempt).andExpectStatus(200);

        final Reviewed text = adjust(attempt.id(), TEACHER, "PROFESSOR", "{\"grade\":\"80\"}");
        assertThat(text.status()).isEqualTo(400);
        assertThat(adjust(attempt.id(), TEACHER, "PROFESSOR", "{\"grade\":80}").status()).isEqualTo(200);

        final Reviewed huge = adjust(attempt.id(), TEACHER, "PROFESSOR", "{\"grade\":1e999}");
        assertThat(huge.status()).isEqualTo(400);
        assertThat(huge.raw()).contains("grade fuera de rango").doesNotContain("decimales");

        final Reviewed decimals = adjust(attempt.id(), TEACHER, "PROFESSOR", "{\"grade\":60.123}");
        assertThat(decimals.status()).isEqualTo(400);
        assertThat(decimals.raw()).contains("grade admite hasta 2 decimales");
    }

    private Reviewed adjust(final UUID attempt, final String user, final String role, final String body) throws Exception {
        final MvcResult result = mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/teacher-total-grade"),
                user, role).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        return new Reviewed(result.getResponse().getStatus(),
                result.getResponse().getContentAsString(StandardCharsets.UTF_8), mapper);
    }

    private Reviewed result(final UUID attempt, final String user, final String role) throws Exception {
        final MvcResult result = mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result"), user, role))
                .andReturn();
        return new Reviewed(result.getResponse().getStatus(),
                result.getResponse().getContentAsString(StandardCharsets.UTF_8), mapper);
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request,
                                                           final String user, final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, user).header(IdentityHeaders.USER_ROLES, role);
    }

    private record Opened(UUID id, List<Long> versions) {
    }

    private record Submitted(int status) {
        void andExpectStatus(final int expected) {
            assertThat(status).as("la entrega").isEqualTo(expected);
        }
    }

    private record Reviewed(int status, String raw, JsonMapper mapper) {
        JsonNode json() {
            return mapper.readTree(raw);
        }
    }
}
