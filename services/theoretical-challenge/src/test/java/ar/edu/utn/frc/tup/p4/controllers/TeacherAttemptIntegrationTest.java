package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * D22 - {@code GET /contents/{contentId}/attempts} y {@code GET /contents/{contentId}/attempts/{attemptId}}, de
 * punta a punta por HTTP sobre H2: la entrega guarda a su alumno, el profesor dueno ve sus intentos y sus
 * respuestas, y nadie mas los ve.
 */
@SpringBootTest
@Transactional
class TeacherAttemptIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String TEACHER = "faf8060a-f223-585a-8e20-7ca9f96d92d4";
    private static final String OTHER_TEACHER = "0c6f4f5e-7d55-4f0c-9d55-3b0f0f8e2a11";
    private static final String STUDENT = "9d11e609-b9ae-5d9f-854b-11238e03ae68";
    private static final String OTHER_STUDENT = "268fe509-e1c5-5ce2-9c60-aee558214a54";
    private static final String ENGINE = "engine-challenge-service";
    private static final String PROFESSOR = "PROFESSOR";
    private static final String TRUE_KEY = "{\"correct_value\":true}";

    @Autowired private WebApplicationContext context;
    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private JdbcTemplate jdbc;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("D22 - al entregar, la evaluacion guarda el student_id del borrador")
    void theSubmissionStoresTheStudentD22() throws Exception {
        final Quiz quiz = quiz(ItemType.TRUE_FALSE, TRUE_KEY);
        final UUID attempt = submitted(quiz, STUDENT, "{\"value\":true}");

        assertThat(evaluations.findByDeliveryId(attempt).orElseThrow().getStudentId()).isEqualTo(STUDENT);
    }

    @Test
    @DisplayName("D22 - el profesor dueno lista las entregas de su contenido con el alumno, la mas nueva primero; "
            + "un intento sin entregar no aparece")
    void theOwnerListsTheSubmissionsWithTheirStudentD22() throws Exception {
        final Quiz quiz = quiz(ItemType.TRUE_FALSE, TRUE_KEY);
        final UUID first = submitted(quiz, STUDENT, "{\"value\":true}");
        final UUID second = submitted(quiz, OTHER_STUDENT, "{\"value\":false}");
        jdbc.update("UPDATE teoricos.evaluation SET closed_at = ? WHERE delivery_id = ?",
                Timestamp.from(Instant.parse("2026-10-01T10:00:00Z")), first);
        jdbc.update("UPDATE teoricos.evaluation SET closed_at = ? WHERE delivery_id = ?",
                Timestamp.from(Instant.parse("2026-10-02T10:00:00Z")), second);
        open(quiz, STUDENT);

        final Response page = call(get(list(quiz.content())), TEACHER, PROFESSOR, TestOrganizations.PRIMARY_HEADER);

        assertThat(page.status()).isEqualTo(200);
        final JsonNode body = page.json();
        assertThat(body.path("total_elements").asLong()).isEqualTo(2);
        assertThat(body.path("items").get(0).path("attempt_id").asString()).isEqualTo(second.toString());
        assertThat(body.path("items").get(0).path("student_id").asString()).isEqualTo(OTHER_STUDENT);
        assertThat(body.path("items").get(0).path("grade").decimalValue()).isEqualByComparingTo("0");
        assertThat(body.path("items").get(1).path("student_id").asString()).isEqualTo(STUDENT);
        assertThat(body.path("items").get(1).path("status").asString()).isEqualTo("GRADED");
        assertThat(body.path("items").get(1).path("grade").decimalValue()).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("D22 - el profesor dueno abre el intento y ve la respuesta del alumno, el puntaje y la clave")
    void theOwnerSeesTheAnswersOfTheAttemptD22() throws Exception {
        final Quiz quiz = quiz(ItemType.TRUE_FALSE, TRUE_KEY);
        final UUID attempt = submitted(quiz, STUDENT, "{\"value\":false}");

        final Response review = call(get(detail(quiz.content(), attempt)), TEACHER, PROFESSOR,
                TestOrganizations.PRIMARY_HEADER);

        assertThat(review.status()).isEqualTo(200);
        final JsonNode body = review.json();
        assertThat(body.path("student_id").asString()).isEqualTo(STUDENT);
        assertThat(body.path("attempt_id").asString()).isEqualTo(attempt.toString());
        final JsonNode question = body.path("questions").get(0);
        assertThat(question.path("student_response").path("value").asBoolean()).isFalse();
        assertThat(question.path("outcome").asString()).isEqualTo("INCORRECT");
        assertThat(question.path("correct_answer").path("correct_value").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("D22 - con una pregunta que corrige el profesor, el profesor ve la respuesta abierta sin nota")
    void theOwnerSeesAnAttemptUnderReviewD22() throws Exception {
        final Quiz quiz = quiz(ItemType.OPEN_ANSWER, "{\"rubric\":\"Explica la herencia\"}");
        final UUID attempt = submitted(quiz, STUDENT, "{\"text\":\"Una clase extiende a otra\"}");

        final Response review = call(get(detail(quiz.content(), attempt)), TEACHER, PROFESSOR,
                TestOrganizations.PRIMARY_HEADER);

        assertThat(review.status()).isEqualTo(200);
        assertThat(review.json().path("status").asString()).isEqualTo("UNDER_REVIEW");
        assertThat(review.json().path("grade").isNull()).isTrue();
        assertThat(review.json().path("questions").get(0).path("student_response").path("text").asString())
                .isEqualTo("Una clase extiende a otra");
    }

    @Test
    @DisplayName("D22 (autorizacion denegada) - otro profesor de la organizacion o el mismo profesor en otra "
            + "organizacion reciben 404, sin alumnos ni respuestas")
    void anotherTeacherOrOrganizationGets404D22() throws Exception {
        final Quiz quiz = quiz(ItemType.TRUE_FALSE, TRUE_KEY);
        final UUID attempt = submitted(quiz, STUDENT, "{\"value\":true}");

        for (final Response denied : List.of(
                call(get(list(quiz.content())), OTHER_TEACHER, PROFESSOR, TestOrganizations.PRIMARY_HEADER),
                call(get(detail(quiz.content(), attempt)), OTHER_TEACHER, PROFESSOR, TestOrganizations.PRIMARY_HEADER),
                call(get(list(quiz.content())), TEACHER, PROFESSOR, TestOrganizations.OTHER_HEADER),
                call(get(detail(quiz.content(), attempt)), TEACHER, PROFESSOR, TestOrganizations.OTHER_HEADER))) {
            assertThat(denied.status()).isEqualTo(404);
            assertThat(denied.raw()).doesNotContain(STUDENT).doesNotContain("questions");
        }
    }

    @Test
    @DisplayName("D22 (autorizacion denegada) - un intento de otro contenido del mismo profesor da 404")
    void anAttemptOfAnotherContentGets404D22() throws Exception {
        final Quiz quiz = quiz(ItemType.TRUE_FALSE, TRUE_KEY);
        final Quiz other = quiz(ItemType.TRUE_FALSE, TRUE_KEY);
        final UUID attempt = submitted(other, STUDENT, "{\"value\":true}");

        final Response review = call(get(detail(quiz.content(), attempt)), TEACHER, PROFESSOR,
                TestOrganizations.PRIMARY_HEADER);

        assertThat(review.status()).isEqualTo(404);
        assertThat(review.raw()).doesNotContain(STUDENT);
        assertThat(call(get(detail(quiz.content(), UUID.randomUUID())), TEACHER, PROFESSOR,
                TestOrganizations.PRIMARY_HEADER).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("D22 (autorizacion denegada) - un alumno, aun el del intento, un servicio y un pedido sin identidad "
            + "no ven los intentos del profesor")
    void studentsServicesAndAnonymousAreDeniedD22() throws Exception {
        final Quiz quiz = quiz(ItemType.TRUE_FALSE, TRUE_KEY);
        final UUID attempt = submitted(quiz, STUDENT, "{\"value\":true}");

        assertThat(call(get(list(quiz.content())), STUDENT, "STUDENT", TestOrganizations.PRIMARY_HEADER).status())
                .isEqualTo(403);
        assertThat(call(get(detail(quiz.content(), attempt)), STUDENT, "STUDENT", TestOrganizations.PRIMARY_HEADER)
                .status()).isEqualTo(403);
        final MvcResult asEngine = mvc.perform(get(detail(quiz.content(), attempt))
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, ENGINE)).andReturn();
        assertThat(asEngine.getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(list(quiz.content()))).andReturn().getResponse().getStatus()).isIn(401, 403);
    }

    @Test
    @DisplayName("D22 - una pagina negativa o un tamano fuera de 1 a 100 dan 400")
    void anInvalidPageGets400D22() throws Exception {
        final Quiz quiz = quiz(ItemType.TRUE_FALSE, TRUE_KEY);

        assertThat(call(get(list(quiz.content())).param("page", "-1"), TEACHER, PROFESSOR,
                TestOrganizations.PRIMARY_HEADER).status()).isEqualTo(400);
        assertThat(call(get(list(quiz.content())).param("size", "101"), TEACHER, PROFESSOR,
                TestOrganizations.PRIMARY_HEADER).status()).isEqualTo(400);
    }

    // ---------------------------------------------------------------- apoyo

    private static String list(final UUID content) {
        return BASE + "/contents/" + content + "/attempts";
    }

    private static String detail(final UUID content, final UUID attempt) {
        return list(content) + "/" + attempt;
    }

    private Quiz quiz(final ItemType type, final String criterion) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("Pregunta " + type, type, "{}", criterion, now);
        final Long bank = items.saveAndFlush(item).getLatestVersion().getId();
        final UUID challenge = UUID.randomUUID();
        final UUID content = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge,
                List.of(new ContentItemRequest(bank, 1, new BigDecimal("100.00"))))).contentId();
        return new Quiz(challenge, content, bank);
    }

    private UUID open(final Quiz quiz, final String student) throws Exception {
        final UUID attempt = UUID.randomUUID();
        final int status = mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\":\"" + attempt + "\",\"theoretical_challenge_id\":\"" + quiz.challenge()
                                + "\",\"student_id\":\"" + student + "\",\"correction_deadline_hours\":72}"))
                .andReturn().getResponse().getStatus();
        assertThat(status).as("la apertura del intento").isEqualTo(201);
        return attempt;
    }

    private UUID submitted(final Quiz quiz, final String student, final String response) throws Exception {
        final UUID attempt = open(quiz, student);
        final DraftAttemptEntity draft = drafts.findByDeliveryId(attempt).orElseThrow();
        // La copia de HU50 se lee despues de abrir: ahi JPA ya escribio el contenido compuesto.
        final long version = ComposedCopies.versionIn(jdbc, quiz.content(), quiz.bankVersion());
        draft.saveAnswers("[{\"item_version_id\":" + version + ",\"response\":" + response + "}]", Instant.now());
        drafts.saveAndFlush(draft);
        final int status = call(post(BASE + "/attempts/" + attempt + "/submit"), student, "STUDENT",
                TestOrganizations.PRIMARY_HEADER).status();
        assertThat(status).as("la entrega").isEqualTo(200);
        return attempt;
    }

    private Response call(final MockHttpServletRequestBuilder request, final String user, final String role,
                          final String organization) throws Exception {
        final MvcResult result = mvc.perform(request.header(IdentityHeaders.PRINCIPAL_TYPE,
                        IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, organization).header(IdentityHeaders.USER_ID, user)
                .header(IdentityHeaders.USER_ROLES, role)).andReturn();
        return new Response(result.getResponse().getStatus(),
                result.getResponse().getContentAsString(StandardCharsets.UTF_8), mapper);
    }

    private record Quiz(UUID challenge, UUID content, Long bankVersion) {
    }

    private record Response(int status, String raw, JsonMapper mapper) {
        JsonNode json() {
            return mapper.readTree(raw);
        }
    }
}
