package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptErrors;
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
 * HU78 (#7230) - El modo del cuestionario viaja en cada lectura del contenido: la respuesta de la
 * composicion, la edicion de puntajes, el listado "Mis cuestionarios", la vista del profesor y la
 * vista del alumno. Con el modo el front sabe si tiene que mostrar el cuestionario del mago.
 *
 * <p>De punta a punta por HTTP, como lo usa el front, con el nombre del wire ({@code quiz_mode}).</p>
 */
@SpringBootTest
class ContentQuizModeReadIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "f1c141a9-69bc-51f4-8221-0d7ab4a7427e";

    @Autowired
    private WebApplicationContext context;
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

    /** Una pregunta que sirve para los dos modos: opcion multiple, 4 opciones, una correcta. */
    @BeforeEach
    void aTeacherWithOneWizardReadyQuestion() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Que hace el hechizo de escarcha", ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"Congela el reloj\",\"Suma puntos\",\"Saca una opcion\",\"Mezcla las opciones\"]}",
                "{\"correct_index\":0}", now);
        final ItemEntity saved = items.save(item);
        itemId = saved.getId();
        versionId = saved.getLatestVersion().getId();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        for (final UUID attempt : attempts) {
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
     * Todas las lecturas de un contenido, con cada modo y sin ninguno.
     *
     * @param sent     el modo enviado al componer, o {@code null}
     * @param expected el modo que tiene que devolver cada lectura
     */
    @ParameterizedTest(name = "quiz_mode enviado {0}")
    @CsvSource(value = {"WIZARD, WIZARD", "STANDARD, STANDARD", "null, STANDARD"}, nullValues = "null")
    @DisplayName("HU78 CA1: el modo viaja en la composicion, los puntajes, el listado y las vistas (el mago, sin vista comun por HU79 CA6)")
    void everyReadReturnsTheQuizModeOfTheContent(final String sent, final String expected) throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);

        // La respuesta de la composicion.
        mvc.perform(asTeacher(post(BASE + "/contents")).contentType(MediaType.APPLICATION_JSON)
                        .content(composition(challenge, sent)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quiz_mode").value(expected));
        final UUID contentId = contentOf(challenge);

        // La edicion de puntajes devuelve la misma ficha que la composicion.
        mvc.perform(asTeacher(put(BASE + "/contents/" + contentId + "/points"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items": [{"item_version_id": %s, "points": 100.00}]}
                                """.formatted(ComposedCopies.versionIn(jdbc, contentId, versionId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quiz_mode").value(expected));

        // Listado: el unico contenido de este profesor.
        mvc.perform(asTeacher(get(BASE + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].content_id").value(contentId.toString()))
                .andExpect(jsonPath("$.items[0].quiz_mode").value(expected));

        // Vista del profesor.
        mvc.perform(asTeacher(get(BASE + "/contents/" + contentId + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quiz_mode").value(expected));

        // Vista del alumno. El mago no tiene vista con todas las preguntas (HU79 CA6): responde 409
        // con la clave que le indica al front que lo resuelva de a una pregunta.
        final UUID attempt = open(challenge);
        if ("WIZARD".equals(expected)) {
            mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/student-view")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(WizardAttemptErrors.SEQUENTIAL_ONLY));
        } else {
            mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/student-view")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.quiz_mode").value(expected));
        }
    }

    /**
     * Cada fila del listado trae su propio modo: el modo pasa por la consulta agrupada, y
     * una columna equivocada ahi les daria a todas las filas el mismo valor.
     */
    @Test
    @DisplayName("HU78: en el listado cada contenido trae su propio modo")
    void eachRowOfTheListingCarriesItsOwnQuizMode() throws Exception {
        compose("STANDARD");
        compose("WIZARD");

        // Primero el mas nuevo: el del mago se compuso ultimo.
        mvc.perform(asTeacher(get(BASE + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.items[0].quiz_mode").value("WIZARD"))
                .andExpect(jsonPath("$.items[1].quiz_mode").value("STANDARD"));
    }

    private void compose(final String mode) throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        mvc.perform(asTeacher(post(BASE + "/contents")).contentType(MediaType.APPLICATION_JSON)
                        .content(composition(challenge, mode)))
                .andExpect(status().isCreated());
    }

    private String composition(final UUID challenge, final String mode) {
        final String quizMode = mode == null ? "" : "\"quiz_mode\": \"" + mode + "\", ";
        return """
                {"challenge_id": "%s", %s"items": [{"item_version_id": %s, "order": 1, "points": 100.00}]}
                """.formatted(challenge, quizMode, versionId);
    }

    private UUID contentOf(final UUID challenge) {
        return UUID.fromString(jdbc.queryForObject(
                "SELECT CAST(id AS VARCHAR) FROM teoricos.contents WHERE challenge_id = ?", String.class, challenge));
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

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}
