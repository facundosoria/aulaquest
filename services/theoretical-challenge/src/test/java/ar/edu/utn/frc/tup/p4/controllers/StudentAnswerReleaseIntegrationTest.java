package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.Decision;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePortStub;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HU74 - La correccion de un intento teorico llega al alumno solo cuando el Motor dice que, con la liberacion que
 * eligio el profesor ({@code correction_release}), la de ese intento ya es visible.
 *
 * <p>Se mira el JSON de las tres respuestas del alumno ({@code review}, {@code result} y {@code submit}) con cada
 * liberacion ({@code ON_PASS}, {@code AFTER_NODE_CLOSE}, {@code NEVER}), visible y retenida, con el Motor caido, y
 * con una verdadero/falso, donde decir {@code INCORRECT} o mostrar un 0 ya revela la clave. El interruptor viejo
 * {@code show_correction} del contenido ya no decide nada.</p>
 */
@SpringBootTest
@Transactional
class StudentAnswerReleaseIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String TEACHER = "faf8060a-f223-585a-8e20-7ca9f96d92d4";
    private static final String STUDENT = "9d11e609-b9ae-5d9f-854b-11238e03ae68";
    private static final String ENGINE = "engine-challenge-service";
    /** La clave de la verdadero/falso: el alumno contesta false, asi que saca 0. */
    private static final String KEY = "{\"correct_value\":true}";

    @Autowired private WebApplicationContext context;
    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private ContentRepository contents;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StudentCorrectionReleasePortStub releases;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        releases.reset();
    }

    @AfterEach
    void tearDown() {
        releases.reset();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = CorrectionRelease.class, names = {"ON_PASS", "AFTER_NODE_CLOSE"})
    @DisplayName("HU74: con la correccion visible, review/result/submit traen la correccion de la version corregida")
    void aVisibleCorrectionIsReleased(final CorrectionRelease release) throws Exception {
        releases.answer(new Decision(release, true));
        // HU74: el interruptor viejo apagado ya no oculta nada.
        final Attempt attempt = wrongTrueFalse(false);

        final JsonNode submit = call(post(BASE + "/attempts/" + attempt.id() + "/submit"));
        final JsonNode result = call(get(BASE + "/attempts/" + attempt.id() + "/result"));
        final JsonNode review = call(get(BASE + "/attempts/" + attempt.id() + "/review"));

        assertThat(submit.path("items").size()).isEqualTo(1);
        assertThat(result.path("items").size()).isEqualTo(1);
        assertThat(review.path("correction_visible").asBoolean()).isTrue();
        assertThat(review.path("answers_revealed").asBoolean()).isTrue();
        assertThat(review.path("submitted_answers_visible").asBoolean()).isTrue();
        assertThat(review.path("correction_release").asString("")).isEqualTo(release.name());
        final JsonNode question = review.path("questions").get(0);
        assertThat(question.path("item_version_id").asLong()).isEqualTo(attempt.version());
        assertThat(question.path("outcome").asString("")).isEqualTo("INCORRECT");
        assertThat(question.path("correct_answer").path("correct_value").asBoolean()).isTrue();
        assertThat(question.path("grading_item_version_id").asLong()).isEqualTo(attempt.version());
        assertThat(question.path("grading_response").path("value").asBoolean()).isFalse();
        // El desafio y la organizacion salen del contenido persistido, no del pedido.
        assertThat(releases.calls()).allSatisfy(call -> {
            assertThat(call.challengeId()).isEqualTo(attempt.challenge());
            assertThat(call.organizationId()).isEqualTo(TestOrganizations.PRIMARY);
            assertThat(call.attemptId()).isEqualTo(attempt.id());
        });
    }

    @Test
    @DisplayName("HU74: ON_PASS no aprobado, AFTER_NODE_CLOSE antes del cierre o Motor caido: nada revela la clave")
    void aWithheldCorrectionRevealsNothing() throws Exception {
        // WITHHELD es lo que devuelve el cliente con tiempo limite, 403/404 o un cuerpo invalido.
        for (final Decision decision : List.of(new Decision(CorrectionRelease.ON_PASS, false),
                new Decision(CorrectionRelease.AFTER_NODE_CLOSE, false), Decision.WITHHELD)) {
            releases.answer(decision);
            final Attempt attempt = wrongTrueFalse(true);

            final Response submit = raw(post(BASE + "/attempts/" + attempt.id() + "/submit"));
            final Response resubmit = raw(post(BASE + "/attempts/" + attempt.id() + "/submit"));
            final Response result = raw(get(BASE + "/attempts/" + attempt.id() + "/result"));
            final Response review = raw(get(BASE + "/attempts/" + attempt.id() + "/review"));

            for (final Response summary : List.of(submit, resubmit, result)) {
                assertThat(summary.status()).isEqualTo(200);
                assertThat(summary.json().path("status").asString("")).isEqualTo("GRADED");
                assertThat(summary.json().path("grade").decimalValue()).isEqualByComparingTo("0.00");
                assertThat(summary.json().path("items").isArray()).isTrue();
                assertThat(summary.json().path("items").size()).as("items vacio con %s", decision).isZero();
            }
            // Sin respuesta del Motor no se sabe si el profesor eligio solo la nota: las respuestas tampoco viajan.
            assertWithheld(review, attempt, decision.release() != null);
            final JsonNode release = review.json().path("correction_release");
            if (decision.release() == null) {
                assertThat(release.isNull()).as("sin respuesta del Motor la liberacion es null").isTrue();
            } else {
                assertThat(release.asString("")).isEqualTo(decision.release().name());
            }
        }
    }

    @Test
    @DisplayName("HU74: NEVER muestra solo la nota: submitted_answers_visible false, aun con show_correction encendido")
    void neverKeepsTheGradeOnlyView() throws Exception {
        // El Motor nunca deberia mandar NEVER visible: aca lo manda igual, y la politica no lo deja pasar.
        releases.answer(new Decision(CorrectionRelease.NEVER, true));
        final Attempt attempt = wrongTrueFalse(true);

        final JsonNode submit = call(post(BASE + "/attempts/" + attempt.id() + "/submit"));
        final JsonNode result = call(get(BASE + "/attempts/" + attempt.id() + "/result"));
        final Response review = raw(get(BASE + "/attempts/" + attempt.id() + "/review"));

        assertThat(submit.path("items").size()).isZero();
        assertThat(result.path("items").size()).isZero();
        assertThat(result.path("grade").decimalValue()).isEqualByComparingTo("0.00");
        assertWithheld(review, attempt, false);
        assertThat(review.json().path("correction_release").asString("")).isEqualTo("NEVER");
    }

    @Test
    @DisplayName("HU74: la revision docente no cambia: el profesor ve la clave aunque el intento haya desaprobado")
    void theTeacherReviewIsUnchanged() throws Exception {
        releases.answer(new Decision(CorrectionRelease.NEVER, false));
        final Attempt attempt = wrongTrueFalse(true);
        call(post(BASE + "/attempts/" + attempt.id() + "/submit"));

        final MvcResult teacher = mvc.perform(get(BASE + "/attempts/" + attempt.id() + "/teacher-review")
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR")).andReturn();

        assertThat(teacher.getResponse().getStatus()).isEqualTo(200);
        final JsonNode question = mapper.readTree(teacher.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("questions").get(0);
        assertThat(question.path("correct_answer").path("correct_value").asBoolean()).isTrue();
        assertThat(question.path("outcome").asString("")).isEqualTo("INCORRECT");
    }

    /**
     * La revision retenida: nada de la correccion viaja. La respuesta del alumno viaja solo si la revision la muestra;
     * con NEVER, o sin respuesta del Motor, tampoco.
     */
    private static void assertWithheld(final Response review, final Attempt attempt, final boolean submittedVisible) {
        assertThat(review.status()).isEqualTo(200);
        final JsonNode body = review.json();
        assertThat(body.path("status").asString("")).isEqualTo("GRADED");
        assertThat(body.path("grade").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(body.path("correction_visible").asBoolean()).isFalse();
        assertThat(body.path("answers_revealed").asBoolean()).isFalse();
        assertThat(body.path("submitted_answers_visible").asBoolean()).isEqualTo(submittedVisible);
        final JsonNode question = body.path("questions").get(0);
        assertThat(question.path("item_version_id").asLong()).isEqualTo(attempt.version());
        assertThat(question.path("answered").asBoolean()).isTrue();
        if (submittedVisible) {
            assertThat(question.path("student_response").path("value").asBoolean()).isFalse();
        } else {
            assertThat(question.path("student_response").isNull()).as("solo la nota").isTrue();
        }
        for (final String hidden : List.of("outcome", "points_obtained", "points_possible", "correct_answer",
                "grading_item_version_id", "grading_payload", "grading_response", "blanks", "teacher_feedback")) {
            assertThat(question.path(hidden).isNull()).as(hidden).isTrue();
        }
        assertThat(review.raw()).doesNotContain("correct_value").doesNotContain("INCORRECT");
    }

    /**
     * Una verdadero/falso de clave true, contestada false: 0 puntos, intento corregido (GRADED).
     *
     * @param showCorrection el valor del interruptor viejo, que ya no decide nada
     */
    private Attempt wrongTrueFalse(final boolean showCorrection) throws Exception {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("La tierra es redonda", ItemType.TRUE_FALSE, "{}", KEY, now);
        final Long bank = items.saveAndFlush(item).getLatestVersion().getId();
        final UUID challenge = UUID.randomUUID();
        final UUID content = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challenge,
                List.of(new ContentItemRequest(bank, 1, new BigDecimal("100.00"))))).contentId();
        if (!showCorrection) {
            final ContentEntity composed = contents.findById(content).orElseThrow();
            composed.setShowCorrection(false);
            contents.saveAndFlush(composed);
        }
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
        final Long version = ComposedCopies.versionIn(jdbc, content, bank);
        final DraftAttemptEntity draft = drafts.findByDeliveryId(attempt).orElseThrow();
        draft.saveAnswers("[{\"item_version_id\":" + version + ",\"response\":{\"value\":false}}]", Instant.now());
        drafts.saveAndFlush(draft);
        return new Attempt(attempt, challenge, version);
    }

    private JsonNode call(final MockHttpServletRequestBuilder request) throws Exception {
        final Response response = raw(request);
        assertThat(response.status()).isEqualTo(200);
        return response.json();
    }

    private Response raw(final MockHttpServletRequestBuilder request) throws Exception {
        final MvcResult result = mvc.perform(request.header(IdentityHeaders.PRINCIPAL_TYPE,
                        IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT")).andReturn();
        return new Response(result.getResponse().getStatus(),
                result.getResponse().getContentAsString(StandardCharsets.UTF_8), mapper);
    }

    private record Attempt(UUID id, UUID challenge, Long version) {
    }

    private record Response(int status, String raw, JsonMapper mapper) {
        JsonNode json() {
            return mapper.readTree(raw);
        }
    }
}
