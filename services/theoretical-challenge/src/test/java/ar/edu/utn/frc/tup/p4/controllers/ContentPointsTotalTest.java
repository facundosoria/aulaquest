package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import jakarta.persistence.EntityManager;
import io.micrometer.core.instrument.MeterRegistry;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU49 - Puntajes con decimales que suman 100 (CI-69), al componer y al editar.
 *
 * <p>De punta a punta, del cuerpo HTTP a la base, con el composer y el editor
 * reales: lo que importa es que un rechazo no deje nada creado ni modificado.</p>
 *
 * <p>Al editar, las preguntas se nombran con las versiones del contenido: desde
 * HU50 son las de las copias que se hicieron al componer, no las del banco.</p>
 *
 * <p>El CA3 (reglas de sorteo que cuentan como {@code cuantos x puntaje}) y su
 * escenario 3 no aplican todavia: el sorteo por etiqueta quedo fuera de alcance
 * (D6) y no hay reglas de sorteo que sumar.</p>
 */
@SpringBootTest
@Transactional
class ContentPointsTotalTest {

    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final String TEACHER = "60d6f526-d66c-5889-9137-ef0f1ab0fa24";
    private static final String ANOTHER_TEACHER = "6d697f00-c552-59a2-bb0a-1834ff1f2e9a";
    private static final String TOTAL_MISMATCH = "points: content.points.total_mismatch; sum: ";
    private static final String TOLERANCE_THREE = "; tolerance: 0.015";
    private static final String HAS_ATTEMPTS = "content.points.has_attempts";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private DraftAttemptRepository draftAttemptRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper mapper;

    private MockMvc mockMvc;
    private UUID challenge;
    private List<Long> questions;
    /** HU50: las versiones que tiene el contenido son las de las copias, no las del banco. */
    private List<Long> contentVersions;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        challenge = UUID.randomUUID();
        questions = List.of(questionOf(TEACHER), questionOf(TEACHER), questionOf(TEACHER));
    }

    // ---------------------------------------------------------------- componer

    /** Escenario 1 y CA1: el reparto en tres que con enteros no se podia expresar. */
    @Test
    @DisplayName("HU49 CA1 / escenario 1 (CI-69): 33,33 + 33,33 + 33,34 se guarda con 2 decimales exactos")
    void hu49Ca1AThreeWayShareIsStored() throws Exception {
        compose("33.33", "33.33", "33.34")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total_points").value(100.00));

        entityManager.flush();
        assertEquals(List.of(new BigDecimal("33.33"), new BigDecimal("33.33"), new BigDecimal("33.34")),
                storedPoints(), "los puntajes no se guardaron exactos");
    }

    /**
     * CA2: un centavo de menos o de mas se rechaza con 422, la clave i18n y la
     * suma actual, y no se crea nada.
     *
     * @param first  el primer puntaje
     * @param second el segundo
     * @param third  el tercero
     * @param sum    la suma que tiene que informar el mensaje
     */
    @ParameterizedTest(name = "{0} + {1} + {2} = {3}")
    @CsvSource({"33.33, 33.33, 33.32, 99.98", "33.33, 33.33, 33.36, 100.02"})
    @DisplayName("HU49 CA2 (D-G): 99,98 y 100,02 dan 422 con la clave i18n y la suma, y no se crea nada")
    void hu49Ca2OffByOneCentIsRejectedAndNothingIsCreated(final String first, final String second,
                                                         final String third, final String sum) throws Exception {
        compose(first, second, third)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value(TOTAL_MISMATCH + sum + TOLERANCE_THREE));

        assertNothingWasCreated();
    }

    /** Escenario 2: el mensaje dice cuanto suma, para que el front diga cuanto falta. */
    @Test
    @DisplayName("HU49 escenario 2: 30 + 30 + 30 se rechaza y el mensaje dice que suma 90")
    void hu49Scenario2TheMessageSaysItAddsUpToNinety() throws Exception {
        compose("30", "30", "30")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(TOTAL_MISMATCH + "90.00" + TOLERANCE_THREE));

        assertNothingWasCreated();
    }

    /** Un puntaje con 3 decimales no cabe en NUMERIC(5,2): se rechaza antes de sumar. */
    @Test
    @DisplayName("HU49: un puntaje con 3 decimales se rechaza al componer y no se crea nada")
    void hu49APointWithThreeDecimalsIsRejectedOnCompose() throws Exception {
        compose("33.333", "33.333", "33.334")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("el puntaje admite hasta 2 decimales")));

        assertNothingWasCreated();
    }

    // ---------------------------------------------------------------- editar

    @Test
    @DisplayName("HU49 CA1: editar puntajes que suman 100 los guarda")
    void hu49Ca1EditingPointsThatAddUpToAHundredStoresThem() throws Exception {
        final String contentId = composed();

        updatePoints(contentId, TEACHER, "50.00", "25.50", "24.50")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_id").value(contentId))
                .andExpect(jsonPath("$.total_points").value(100.00));

        entityManager.flush();
        entityManager.clear();
        assertEquals(List.of(new BigDecimal("50.00"), new BigDecimal("25.50"), new BigDecimal("24.50")),
                storedPoints());
    }

    /**
     * CA2 al editar: no se modifica nada, ni un puntaje.
     *
     * @param third el tercer puntaje
     * @param sum   la suma que tiene que informar el mensaje
     */
    @ParameterizedTest(name = "suma {1}")
    @CsvSource({"24.48, 99.98", "24.52, 100.02"})
    @DisplayName("HU49 CA2: editar a 99,98 o 100,02 da 422 con la suma y no modifica nada")
    void hu49Ca2EditingToOffByOneCentIsRejectedAndNothingChanges(final String third, final String sum)
            throws Exception {
        final String contentId = composed();

        updatePoints(contentId, TEACHER, "50.00", "25.50", third)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(TOTAL_MISMATCH + sum + TOLERANCE_THREE));

        assertPointsUnchanged();
    }

    @Test
    @DisplayName("HU49: editar a un puntaje con 3 decimales se rechaza y no modifica nada")
    void hu49EditingToThreeDecimalsIsRejected() throws Exception {
        final String contentId = composed();

        updatePoints(contentId, TEACHER, "33.333", "33.333", "33.334")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("el puntaje admite hasta 2 decimales")));

        assertPointsUnchanged();
    }

    /** HU53 sustituye el rechazo por un pedido durable de recalculo. */
    @Test
    @DisplayName("HU53 / HU49: un contenido con entregas permite editar y registra el recalculo")
    void hu53AContentWithSubmissionsQueuesRecalculation() throws Exception {
        final String contentId = composed();
        submissionOf(contentId, false);

        updatePoints(contentId, TEACHER, "50.00", "25.50", "24.50")
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from teoricos.recalculation where content_id = ?",
                Integer.class, UUID.fromString(contentId))).isEqualTo(1);
    }

    /**
     * Revision del PR: el alumno ya vio los puntajes en su vista; corregirlo con otros
     * romperia lo que dice V6 (un contenido compuesto sigue diciendo lo mismo).
     */
    @Test
    @DisplayName("HU49: un contenido con un intento abierto, aun sin entregar, no se edita (409)")
    void hu49AContentWithAnOpenAttemptAnswers409() throws Exception {
        final String contentId = composed();
        openAttemptOf(contentId, false);

        updatePoints(contentId, TEACHER, "50.00", "25.50", "24.50")
                .andExpect(status().isConflict())
                // La clave sola: el texto va en los diccionarios del front.
                .andExpect(jsonPath("$.message", containsString(HAS_ATTEMPTS)));

        assertPointsUnchanged();
    }

    /** HU20: lo dado de baja no cuenta como intento ni como entrega. */
    @Test
    @DisplayName("HU49 (HU20): un intento y una entrega dados de baja no bloquean la edicion")
    void hu49DeletedAttemptsAndSubmissionsDoNotBlockTheEdit() throws Exception {
        final String contentId = composed();
        openAttemptOf(contentId, true);
        submissionOf(contentId, true);

        updatePoints(contentId, TEACHER, "50.00", "25.50", "24.50")
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("HU49: el pedido tiene que traer exactamente las preguntas del contenido")
    void hu49TheRequestMustNameExactlyTheQuestionsOfTheContent() throws Exception {
        final String contentId = composed();

        // Falta una pregunta.
        updatePointsOf(contentId, TEACHER, contentVersions.subList(0, 2), "50.00", "50.00")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("items: content.points.questions_mismatch"));
        // HU50: la version del banco que se mando al componer no es la del contenido, es la de su copia.
        updatePointsOf(contentId, TEACHER, List.of(questions.get(0), contentVersions.get(1), contentVersions.get(2)),
                "50.00", "25.50", "24.50")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("items: content.points.questions_mismatch"));
        // La misma pregunta dos veces.
        updatePointsOf(contentId, TEACHER,
                List.of(contentVersions.get(0), contentVersions.get(0), contentVersions.get(1)),
                "50.00", "25.50", "24.50")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("hay una pregunta incluida dos veces")));

        assertPointsUnchanged();
    }

    // ---------------------------------------------------------- autorizacion

    @Test
    @DisplayName("HU49 / HU18-CA3: el dueno del contenido puede editar sus puntajes")
    void hu49TheOwnerCanEdit() throws Exception {
        final String contentId = composed();

        updatePoints(contentId, TEACHER, "50.00", "25.50", "24.50").andExpect(status().isOk());
    }

    @Autowired
    private MeterRegistry metrics;

    @Test
    @DisplayName("HU49 / HU18-CA3 (D8): otro profesor recibe 403 y se cuenta como ownership, no cambia nada")
    void hu49AnotherTeacherIsForbiddenAndCountedAsOwnership() throws Exception {
        final String contentId = composed();

        final double before = metrics.counter("teoricos.access.denied", "reason", "ownership").count();
        final double roles = metrics.counter("teoricos.access.denied", "reason", "role").count();

        updatePoints(contentId, ANOTHER_TEACHER, "50.00", "25.50", "24.50")
                .andExpect(status().isNotFound());

        assertThat(metrics.counter("teoricos.access.denied", "reason", "ownership").count())
                .isEqualTo(before + 1);
        assertThat(metrics.counter("teoricos.access.denied", "reason", "role").count())
                .isEqualTo(roles);

        assertPointsUnchanged();
    }

    @Test
    @DisplayName("HU49 / HU18-CA3: un alumno recibe 403 y no cambia nada")
    void hu49AStudentIsForbidden() throws Exception {
        final String contentId = composed();

        mockMvc.perform(put(PATH + "/" + contentId + "/points")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b583e69c-cb6c-50a9-83d7-63e2ce959700")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(contentVersions, "50.00", "25.50", "24.50")))
                .andExpect(status().isForbidden());

        assertPointsUnchanged();
    }

    @Test
    @DisplayName("HU49 / HU18: un microservicio recibe 403 y no cambia nada")
    void hu49AServiceIsForbidden() throws Exception {
        final String contentId = composed();

        mockMvc.perform(put(PATH + "/" + contentId + "/points")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(contentVersions, "50.00", "25.50", "24.50")))
                .andExpect(status().isForbidden());

        assertPointsUnchanged();
    }

    @Test
    @DisplayName("HU49 / HU18: sin identidad del gateway es 401 y no cambia nada")
    void hu49WithoutIdentityIsUnauthorized() throws Exception {
        final String contentId = composed();

        mockMvc.perform(put(PATH + "/" + contentId + "/points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(contentVersions, "50.00", "25.50", "24.50")))
                .andExpect(status().isUnauthorized());

        assertPointsUnchanged();
    }

    @Test
    @DisplayName("HU49 (HU20): un contenido dado de baja da 404 y no cambia nada")
    void hu49ADeletedContentAnswers404() throws Exception {
        final String contentId = composed();
        jdbc.update("UPDATE teoricos.contents SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?",
                UUID.fromString(contentId));
        entityManager.clear();

        updatePoints(contentId, TEACHER, "50.00", "25.50", "24.50")
                .andExpect(status().isNotFound());

        assertPointsUnchanged();
    }

    @Test
    @DisplayName("HU49: un contenido que no existe da 404")
    void hu49AContentThatDoesNotExistAnswers404() throws Exception {
        updatePointsOf(UUID.randomUUID().toString(), TEACHER, questions, "50.00", "25.50", "24.50")
                .andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- apoyo

    private String composed() throws Exception {
        final String body = compose("33.33", "33.33", "33.34")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final String contentId = mapper.readTree(body).get("content_id").asString();
        entityManager.flush();
        contentVersions = jdbc.queryForList(
                "SELECT item_version_id FROM teoricos.content_items WHERE content_id = ? ORDER BY item_order",
                Long.class, UUID.fromString(contentId));
        return contentId;
    }

    /** Un intento abierto: el borrador que crea la apertura (HU65). */
    private void openAttemptOf(final String contentId, final boolean deleted) {
        final Instant now = Instant.now();
        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(UUID.randomUUID())
                .contentId(UUID.fromString(contentId)).studentId("b583e69c-cb6c-50a9-83d7-63e2ce959700").createdAt(now).updatedAt(now).build();
        if (deleted) {
            draft.markDeleted(now);
        }
        draftAttemptRepository.saveAndFlush(draft);
    }

    /** Una entrega; por SQL porque la entidad trae su id asignado y JPA la toma como ya existente. */
    private void submissionOf(final String contentId, final boolean deleted) {
        jdbc.update("""
                INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction, created_at, deleted_at)
                VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', CURRENT_TIMESTAMP, ?)
                """, UUID.randomUUID(), UUID.randomUUID(), UUID.fromString(contentId),
                deleted ? Timestamp.from(Instant.now()) : null);
    }

    private void assertNothingWasCreated() {
        entityManager.flush();
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?",
                Integer.class, challenge), "se creo un contenido");
    }

    private void assertPointsUnchanged() {
        entityManager.flush();
        entityManager.clear();
        assertEquals(List.of(new BigDecimal("33.33"), new BigDecimal("33.33"), new BigDecimal("33.34")),
                storedPoints(), "se modifico un puntaje");
    }

    private List<BigDecimal> storedPoints() {
        return jdbc.queryForList("""
                SELECT ci.points FROM teoricos.content_items ci
                JOIN teoricos.contents c ON c.id = ci.content_id
                WHERE c.challenge_id = ? ORDER BY ci.item_order
                """, BigDecimal.class, challenge);
    }

    private ResultActions compose(final String... points) throws Exception {
        final List<String> items = new ArrayList<>();
        for (int i = 0; i < points.length; i++) {
            items.add("{\"item_version_id\": %s, \"order\": %d, \"points\": %s}"
                    .formatted(questions.get(i), i + 1, points[i]));
        }
        return mockMvc.perform(post(PATH)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\": \"%s\", \"items\": [%s]}".formatted(challenge, String.join(",", items))));
    }

    private ResultActions updatePoints(final String contentId, final String teacher, final String... points)
            throws Exception {
        return updatePointsOf(contentId, teacher, contentVersions, points);
    }

    private ResultActions updatePointsOf(final String contentId, final String teacher, final List<Long> versions,
                                         final String... points) throws Exception {
        return mockMvc.perform(put(PATH + "/" + contentId + "/points")
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content(pointsBody(versions, points)));
    }

    private static String pointsBody(final List<Long> versions, final String... points) {
        final List<String> items = new ArrayList<>();
        for (int i = 0; i < points.length; i++) {
            items.add("{\"item_version_id\": %s, \"points\": %s}".formatted(versions.get(i), points[i]));
        }
        return "{\"items\": [%s]}".formatted(String.join(",", items));
    }

    private Long questionOf(final String authorId) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion("Que es un puerto", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", now);
        final ItemEntity saved = itemRepository.save(item);
        entityManager.flush();
        return saved.getLatestVersion().getId();
    }
}

