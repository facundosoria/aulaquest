package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU71 - La escala de nota viaja en cada lectura del contenido: la vista del profesor, el
 * listado "Mis cuestionarios", la vista del alumno y el resultado del intento, en todos sus estados.
 *
 * <p>De punta a punta por HTTP, de la composicion al resultado. Tambien fija la otra
 * mitad de D15: la escala es solo de presentacion, asi que los puntajes y la nota siguen
 * viajando sobre 100 sea cual sea la escala; dividir por 10 es tarea del front.</p>
 */
@SpringBootTest
class ContentGradeScaleReadIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "df18f594-3dfd-58dc-9007-97d7e9005309";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ContentComposer composer;
    @Autowired
    private ItemRepository items;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String teacher;
    private Long itemId;
    private Long versionId;
    private final List<UUID> challenges = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();

    @BeforeEach
    void aTeacherWithOneTrueFalseQuestion() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        itemId = saved.getId();
        versionId = saved.getLatestVersion().getId();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        for (final UUID attempt : attempts) {
            jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                    + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attempt);
            jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attempt);
            jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attempt);
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", attempt.toString());
        }
        for (final UUID challenge : challenges) {
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
            jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
            jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
            jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        }
        ComposedCopies.deleteCopiesOf(jdbc, itemId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
    }

    /**
     * Todas las lecturas de un contenido, con la escala enviada, con la otra y sin ninguna.
     *
     * @param sent     la escala enviada al componer, o {@code null}
     * @param expected la escala que tiene que devolver cada lectura
     */
    @ParameterizedTest(name = "escala enviada {0}")
    @CsvSource(value = {"10, 10", "100, 100", "null, 100"}, nullValues = "null")
    @DisplayName("HU71: la escala viaja en la vista del profesor, el listado, la vista del alumno y el resultado")
    void everyReadReturnsTheScaleOfTheContent(final Integer sent, final int expected) throws Exception {
        final UUID challenge = compose(sent);
        final UUID contentId = UUID.fromString(jdbc.queryForObject(
                "SELECT CAST(id AS VARCHAR) FROM teoricos.contents WHERE challenge_id = ?", String.class, challenge));

        // Vista del profesor: la escala, y los puntajes siguen sobre 100.
        mvc.perform(asTeacher(get(BASE + "/contents/" + contentId + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade_scale").value(expected))
                .andExpect(jsonPath("$.questions[0].points").value(100.00));

        // Listado: el unico contenido de este profesor.
        mvc.perform(asTeacher(get(BASE + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].content_id").value(contentId.toString()))
                .andExpect(jsonPath("$.items[0].grade_scale").value(expected))
                .andExpect(jsonPath("$.items[0].total_points").value(100.00));

        final UUID attempt = open(challenge);

        // Vista del alumno: la escala, y los puntajes siguen sobre 100.
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade_scale").value(expected))
                .andExpect(jsonPath("$.questions[0].points").value(100.00));

        // Resultado con el intento abierto: todavia sin nota, pero el front ya tiene la escala.
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.grade").doesNotExist())
                .andExpect(jsonPath("$.grade_scale").value(expected));

        answerCorrectly(attempt);

        // La entrega responde con el resultado: corregido sobre 100, mas la escala.
        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("GRADED"))
                .andExpect(jsonPath("$.grade").value(100.00))
                .andExpect(jsonPath("$.items[0].points_possible").value(100.00))
                .andExpect(jsonPath("$.grade_scale").value(expected));

        // Lo mismo, leido de nuevo despues.
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("GRADED"))
                .andExpect(jsonPath("$.grade").value(100.00))
                .andExpect(jsonPath("$.grade_scale").value(expected));
    }

    /** Una entrega sin respuestas es NO_ANSWERS: no hay nota para mostrar, pero la escala viaja igual. */
    @Test
    @DisplayName("HU71: una entrega sin respuestas (NO_ANSWERS) tambien trae la escala")
    void aSubmissionWithoutAnswersStillReturnsTheScale() throws Exception {
        final UUID attempt = open(compose(10));

        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_ANSWERS"))
                .andExpect(jsonPath("$.grade").doesNotExist())
                .andExpect(jsonPath("$.grade_scale").value(10));
    }

    /** Un intento con el plazo vencido y todavia sin entregar (DEADLINE_PASSED) tambien trae la escala. */
    @Test
    @DisplayName("HU71: un intento con el plazo vencido (DEADLINE_PASSED) tambien trae la escala")
    void anAttemptPastItsDeadlineStillReturnsTheScale() throws Exception {
        final UUID challenge = compose(10);
        final UUID attempt = open(challenge);
        jdbc.update("UPDATE teoricos.draft_attempt SET closes_at = ? WHERE delivery_id = ?",
                Timestamp.from(Instant.parse("2020-01-01T00:00:00Z")), attempt);

        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEADLINE_PASSED"))
                .andExpect(jsonPath("$.grade_scale").value(10));
    }

    /**
     * Cada fila del listado trae su propia escala: la escala pasa por la consulta
     * agrupada, y una columna equivocada ahi les daria a todas las filas el mismo valor.
     */
    @Test
    @DisplayName("HU71: en el listado cada contenido trae su propia escala")
    void eachRowOfTheListingCarriesItsOwnScale() throws Exception {
        final UUID first = compose(100);
        final UUID second = compose(10);
        // El reloj compartido puede dar el mismo instante: el fixture debe fijar el orden que comprueba.
        jdbc.update("UPDATE teoricos.contents SET created_at = ? WHERE challenge_id = ?",
                Timestamp.from(Instant.parse("2026-10-01T10:00:00Z")), first);
        jdbc.update("UPDATE teoricos.contents SET created_at = ? WHERE challenge_id = ?",
                Timestamp.from(Instant.parse("2026-10-01T11:00:00Z")), second);

        // Primero el mas nuevo: el de escala 10 se compuso ultimo.
        mvc.perform(asTeacher(get(BASE + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.items[0].grade_scale").value(10))
                .andExpect(jsonPath("$.items[1].grade_scale").value(100));
    }

    /**
     * Un intento queda atado al contenido vigente cuando se abrio (HU65).
     * Recomponer el desafio con otra escala cambia la escala de los intentos que se
     * abren despues, nunca la de los que ya estaban abiertos.
     */
    @Test
    @DisplayName("HU71: recomponer con otra escala no cambia la de los intentos ya abiertos")
    void recomposingDoesNotChangeTheScaleOfAttemptsAlreadyOpen() throws Exception {
        final UUID challenge = compose(100);
        final UUID before = open(challenge);
        compose(challenge, 10);
        final UUID after = open(challenge);

        mvc.perform(asStudent(get(BASE + "/attempts/" + before + "/result")))
                .andExpect(jsonPath("$.grade_scale").value(100));
        mvc.perform(asStudent(get(BASE + "/attempts/" + before + "/student-view")))
                .andExpect(jsonPath("$.grade_scale").value(100));
        mvc.perform(asStudent(get(BASE + "/attempts/" + after + "/result")))
                .andExpect(jsonPath("$.grade_scale").value(10));
        mvc.perform(asStudent(get(BASE + "/attempts/" + after + "/student-view")))
                .andExpect(jsonPath("$.grade_scale").value(10));
    }

    private UUID compose(final Integer scale) {
        final UUID challenge = UUID.randomUUID();
        compose(challenge, scale);
        return challenge;
    }

    private void compose(final UUID challenge, final Integer scale) {
        if (!challenges.contains(challenge)) {
            challenges.add(challenge);
        }
        composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challenge,
                List.of(new ContentItemRequest(versionId, 1, new BigDecimal("100.00"))), scale));
    }

    private UUID open(final UUID challenge) throws Exception {
        final UUID attempt = UUID.randomUUID();
        attempts.add(attempt);
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72, "closes_at": null}
                                """.formatted(attempt, challenge, STUDENT)))
                .andExpect(status().isCreated());
        return attempt;
    }

    private void answerCorrectly(final UUID attempt) throws Exception {
        mvc.perform(asStudent(put(BASE + "/attempts/" + attempt + "/draft"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers": [{"item_version_id": %s, "response": {"value": true}}]}
                                """.formatted(copyIn(attempt, versionId))))
                .andExpect(status().isOk());
    }

    /**
     * HU50 (CI-72): el alumno responde la copia que tiene el contenido de su intento,
     * no la version del banco.
     *
     * @param attempt       el intento
     * @param bankVersionId la version del banco que se eligio al componer
     * @return la version de la copia en el contenido del intento
     */
    private long copyIn(final UUID attempt, final long bankVersionId) {
        final UUID contentId = jdbc.queryForObject("SELECT content_id FROM teoricos.draft_attempt WHERE delivery_id = ?",
                UUID.class, attempt);
        return ComposedCopies.versionIn(jdbc, contentId, bankVersionId);
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}
