package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.impl.EarlierVersionPointsSync;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Edicion del cuestionario: el PUT crea una version nueva con preguntas, orden y puntajes; los intentos
 * abiertos y entregados siguen con la suya, y un rechazo no deja ni el contenido nuevo ni la baja del anterior.
 *
 * <p>La edicion recompone (el contenido nuevo tiene otro id): lo que se prueba es que quede un
 * unico contenido vigente por desafio sin intentos (con intentos, el anterior queda vivo para ellos), que no se publique un evento nuevo para el motor y que cada
 * rechazo deje todo como estaba.</p>
 */
@SpringBootTest
@Transactional
class ContentEditTest {

    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final String ITEMS_PREVIEW = "/api/theoretical-challenge/items/impact-preview";
    private static final String TEACHER = "60000000-0000-4000-8000-000000000001";
    private static final String ANOTHER_TEACHER = "60000000-0000-4000-8000-000000000002";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private DraftAttemptRepository draftAttemptRepository;
    @Autowired
    private ContentRepository contentRepository;
    @Autowired
    private EarlierVersionPointsSync pointsSync;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper mapper;

    private MockMvc mockMvc;
    private UUID challenge;
    private Long first;
    private Long second;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        challenge = UUID.randomUUID();
        first = questionOf(TEACHER, "Que es un puerto");
        second = questionOf(TEACHER, "Que es un socket");
    }

    @Test
    @DisplayName("Edicion: reemplaza las preguntas, deja un unico contenido vigente y da de baja el anterior")
    void editReplacesTheQuestionsAndLeavesOneActiveContent() throws Exception {
        final String original = compose(first);

        final String body = edit(original, TEACHER, challenge, items(second, "60", first, "40"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_points").value(100.00))
                .andReturn().getResponse().getContentAsString();
        final String edited = mapper.readTree(body).get("content_id").asString();
        entityManager.flush();

        assertThat(edited).isNotEqualTo(original);
        assertThat(activeContents()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM teoricos.contents WHERE id = ?",
                Boolean.class, UUID.fromString(original))).isTrue();
        mockMvc.perform(get(PATH + "/by-challenge/" + challenge).headers(teacherHeaders(TEACHER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.content_id").value(edited))
                .andExpect(jsonPath("$.content.questions.length()").value(2))
                .andExpect(jsonPath("$.content.questions[0].statement").value("Que es un socket"))
                .andExpect(jsonPath("$.content.questions[0].points").value(60.00))
                .andExpect(jsonPath("$.open_attempts").value(0));
    }

    @Test
    @DisplayName("F-01: editar crea una version nueva con last_edited_by y conserva la propiedad TEACHER")
    void editCreatesANewVersionAndRecordsTheEditor() throws Exception {
        final String original = compose(first);

        final String body = edit(original, TEACHER, challenge, items(second, "60", first, "40"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        final String edited = mapper.readTree(body).get("content_id").asString();
        entityManager.flush();

        final Map<String, Object> originalRow = jdbc.queryForMap(
                "SELECT owner_type, owner_id, created_by, last_edited_by FROM teoricos.contents WHERE id = ?",
                UUID.fromString(original));
        final Map<String, Object> editedRow = jdbc.queryForMap(
                "SELECT owner_type, owner_id, created_by, last_edited_by FROM teoricos.contents WHERE id = ?",
                UUID.fromString(edited));
        assertThat(edited).isNotEqualTo(original);
        assertThat(originalRow.get("owner_type")).isEqualTo("TEACHER");
        assertThat(originalRow.get("owner_id")).isEqualTo(UUID.fromString(TEACHER));
        assertThat(editedRow.get("owner_type")).isEqualTo("TEACHER");
        assertThat(editedRow.get("owner_id")).isEqualTo(UUID.fromString(TEACHER));
        assertThat(editedRow.get("last_edited_by")).isEqualTo(UUID.fromString(TEACHER));
    }

    @Test
    @DisplayName("Edicion: no publica un evento nuevo para el motor, que ya conoce el desafio")
    void editPublishesNoNewEngineEvent() throws Exception {
        final String original = compose(first);
        entityManager.flush();
        final int before = jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event", Integer.class);

        edit(original, TEACHER, challenge, items(second, "100")).andExpect(status().isOk());
        entityManager.flush();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event", Integer.class))
                .isEqualTo(before);
    }

    @Test
    @DisplayName("Edicion con un intento abierto: el intento sigue con su version y los nuevos reciben la editada")
    void anOpenAttemptKeepsItsVersion() throws Exception {
        final String original = compose(first);
        final UUID attempt = openAttemptOf(original);
        final JsonNode saved = savedQuestion();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                questionEdit(saved.get("item_id").asLong(), "Que es un puerto TCP"))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertKeepsItsVersion(original, saved.get("item_id").asLong());
        assertThat(jdbc.queryForObject("SELECT content_id FROM teoricos.draft_attempt WHERE delivery_id = ?",
                UUID.class, attempt)).isEqualTo(UUID.fromString(original));
        assertThat(savedQuestion().get("statement").asString()).isEqualTo("Que es un puerto TCP");
    }

    @Test
    @DisplayName("Edicion con una entrega: la entrega conserva su version y la edicion crea otra")
    void aSubmissionKeepsItsVersion() throws Exception {
        final String original = compose(first);
        submissionOf(original);
        final JsonNode saved = savedQuestion();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                questionEdit(saved.get("item_id").asLong(), "Que es un puerto TCP"))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertKeepsItsVersion(original, saved.get("item_id").asLong());
    }

    @Test
    @DisplayName("D23 / O-1: agregar una pregunta crea otra composicion y no cambia la nota de la entrega")
    void addingAQuestionDoesNotChangeASubmittedGrade() throws Exception {
        final String original = compose(first);
        final long savedVersion = savedQuestion().get("item_version_id").asLong();
        final UUID delivery = gradedSubmissionOf(original);

        edit(original, TEACHER, challenge, items(savedVersion, "50", second, "50"))
                .andExpect(status().isOk());
        entityManager.flush();

        assertFrozenGrade(delivery, original);
    }

    @Test
    @DisplayName("D23 / O-1: quitar una pregunta crea otra composicion y no cambia la nota de la entrega")
    void removingAQuestionDoesNotChangeASubmittedGrade() throws Exception {
        final String original = compose(first);
        final long savedVersion = savedQuestion().get("item_version_id").asLong();
        final String expanded = mapper.readTree(edit(original, TEACHER, challenge,
                items(savedVersion, "50", second, "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content_id").asString();
        final UUID delivery = gradedSubmissionOf(expanded);

        edit(expanded, TEACHER, challenge, items(second, "100"))
                .andExpect(status().isOk());
        entityManager.flush();

        assertFrozenGrade(delivery, expanded);
    }

    private UUID gradedSubmissionOf(final String contentId) {
        final UUID delivery = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction, grade, created_at)
                VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', 75.00, CURRENT_TIMESTAMP)
                """, UUID.randomUUID(), delivery, UUID.fromString(contentId));
        return delivery;
    }

    private void assertFrozenGrade(final UUID delivery, final String contentId) {
        assertThat(jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, delivery)).isEqualByComparingTo("75.00");
        assertThat(jdbc.queryForObject("SELECT content_id FROM teoricos.evaluation WHERE delivery_id = ?",
                UUID.class, delivery)).isEqualTo(UUID.fromString(contentId));
    }

    @Test
    @DisplayName("Edicion: la version anterior, viva para sus intentos, ya no es la vigente y no se edita")
    void anEarlierVersionKeptForItsAttemptsIsNotEditable() throws Exception {
        final String original = compose(first);
        openAttemptOf(original);
        edit(original, TEACHER, challenge, items(second, "100")).andExpect(status().isOk());
        entityManager.flush();

        edit(original, TEACHER, challenge, items(first, "100")).andExpect(status().isConflict());
    }

    /**
     * El contenido anterior sigue vivo y mostrando la version que vio el alumno, y el nuevo es el vigente.
     * D23: su copia recibe tambien la edicion como version nueva, para que el recalculo alcance las entregas.
     */
    private void assertKeepsItsVersion(final String original, final long copy) {
        assertThat(activeContents()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM teoricos.contents WHERE id = ?",
                Boolean.class, UUID.fromString(original))).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?",
                Integer.class, copy)).as("la copia del intento recibe la edicion como version nueva (D23)")
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT v.statement FROM teoricos.content_items ci "
                        + "JOIN teoricos.item_versions v ON v.id = ci.item_version_id WHERE ci.content_id = ?",
                String.class, UUID.fromString(original))).isEqualTo("Que es un puerto");
    }

    @Test
    @DisplayName("Edicion (CI-69): puntajes que no suman 100 dan 422")
    void pointsThatDoNotAddUpAreRejected() throws Exception {
        final String original = compose(first);

        // Que no quede nada a medias lo prueba ContentEditRollbackTest: aca la transaccion es la del test.
        edit(original, TEACHER, challenge, items(second, "90"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("Edicion / HU18-CA3: otro profesor recibe 404 y no cambia nada")
    void anotherTeacherIsForbidden() throws Exception {
        final String original = compose(first);

        edit(original, ANOTHER_TEACHER, challenge, items(second, "100")).andExpect(status().isNotFound());

        assertUntouched(original);
    }

    @Test
    @DisplayName("Edicion / HU18-CA3: un alumno recibe 403")
    void aStudentIsForbidden() throws Exception {
        final String original = compose(first);

        mockMvc.perform(put(PATH + "/" + original)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "60000000-0000-4000-8000-000000000005")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(editBody(challenge, items(second, "100"), "")))
                .andExpect(status().isForbidden());

        assertUntouched(original);
    }

    @Test
    @DisplayName("Edicion / HU18: sin identidad del gateway es 401")
    void withoutIdentityIsUnauthorized() throws Exception {
        final String original = compose(first);

        mockMvc.perform(put(PATH + "/" + original).contentType(MediaType.APPLICATION_JSON)
                        .content(editBody(challenge, items(second, "100"), "")))
                .andExpect(status().isUnauthorized());

        assertUntouched(original);
    }

    @Test
    @DisplayName("Edicion: un contenido que no existe da 404")
    void aContentThatDoesNotExistAnswers404() throws Exception {
        edit(UUID.randomUUID().toString(), TEACHER, challenge, items(second, "100"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Edicion: un challenge_id que no es el del contenido da 400 y no cambia nada")
    void aForeignChallengeIdIsRejected() throws Exception {
        final String original = compose(first);

        edit(original, TEACHER, UUID.randomUUID(), items(second, "100")).andExpect(status().isBadRequest());

        assertUntouched(original);
    }

    @Test
    @DisplayName("Edicion: un contenido que ya fue reemplazado no es el vigente y da 409")
    void aReplacedContentCannotBeEditedAgain() throws Exception {
        final String original = compose(first);
        edit(original, TEACHER, challenge, items(second, "100")).andExpect(status().isOk());
        entityManager.flush();

        edit(original, TEACHER, challenge, items(first, "100")).andExpect(status().isConflict());
        assertThat(activeContents()).isEqualTo(1);
    }

    @Test
    @DisplayName("Edicion: el cambio de una pregunta guardada viaja en el PUT y queda en el contenido nuevo")
    void aSavedQuestionChangesTogetherWithTheContent() throws Exception {
        final String original = compose(first);
        final JsonNode saved = savedQuestion();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                questionEdit(saved.get("item_id").asLong(), "Que es un puerto TCP"))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertThat(activeContents()).isEqualTo(1);
        assertThat(savedQuestion().get("statement").asString()).isEqualTo("Que es un puerto TCP");
    }

    @Test
    @DisplayName("Historial: la pregunta editada queda con su orden y su enunciado, recortado a 120 caracteres")
    void theHistoryNamesTheEditedQuestion() throws Exception {
        final String original = compose(first);
        final JsonNode saved = savedQuestion();
        final String statement = "Que es un puerto TCP " + "x".repeat(120);

        final String edited = mapper.readTree(edit(original, TEACHER, challenge,
                        items(saved.get("item_version_id").asLong(), "100"),
                        questionEdit(saved.get("item_id").asLong(), statement))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content_id").asString();
        entityManager.flush();

        final JsonNode detail = mapper.readTree(jdbc.queryForObject("SELECT detail::text FROM teoricos.challenge_history "
                + "WHERE content_id = ? AND operation = 'EDIT_QUESTION_TEXT'", String.class, UUID.fromString(edited)));
        assertThat(detail.get("edited_item_ids").get(0).asLong()).isEqualTo(saved.get("item_id").asLong());
        assertThat(detail.get("edited_questions").size()).isEqualTo(1);
        assertThat(detail.get("edited_questions").get(0).get("order").asInt()).isEqualTo(1);
        assertThat(detail.get("edited_questions").get(0).get("statement").asString())
                .isEqualTo(statement.substring(0, 120));
    }

    @Test
    @DisplayName("D23: cambiar la clave con una entrega edita tambien la copia que contesto el alumno")
    void aKeyChangeReachesTheCopyTheSubmissionAnswered() throws Exception {
        final String original = compose(first);
        submissionOf(original);
        final JsonNode saved = savedQuestion();
        final long earlierCopy = saved.get("item_id").asLong();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                keyChange(earlierCopy)).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?",
                Integer.class, earlierCopy)).as("la copia del contenido anterior tiene la version nueva")
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM teoricos.contents WHERE id = ?",
                Boolean.class, UUID.fromString(original))).as("el contenido anterior sigue vivo").isTrue();
    }

    @Test
    @DisplayName("QA H-01: la ponderacion del cuestionario vigente llega a la version anterior que tiene las entregas")
    void aNewWeightingReachesTheEarlierVersionWithTheSubmissions() throws Exception {
        final String original = composeTwo();
        submissionOf(original);
        final List<Long> originalVersions = versionsOf(original);
        final String current = mapper.readTree(edit(original, TEACHER, challenge,
                        items(originalVersions.get(0), "50", originalVersions.get(1), "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content_id").asString();
        entityManager.flush();
        final List<Long> currentVersions = versionsOf(current);

        mockMvc.perform(put(PATH + "/" + current + "/points").headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(currentVersions.get(0), "20", currentVersions.get(1), "80")))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertThat(pointsOf(original)).as("la version de la entrega recibe los puntajes nuevos")
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("20"), new BigDecimal("80"));
        assertThat(pointsOf(current)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("20"), new BigDecimal("80"));
        final String earlierDetail = jdbc.queryForObject("SELECT detail::text FROM teoricos.challenge_history "
                + "WHERE content_id = ? AND operation = 'EDIT_POINTS'", String.class, UUID.fromString(original));
        assertThat(earlierDetail).as("la version anterior guarda su propio antes y despues")
                .contains("\"before\"").contains("\"after\"");
        for (final String version : List.of(original, current)) {
            assertThat(jdbc.queryForObject("SELECT last_edited_by FROM teoricos.contents WHERE id = ?",
                    UUID.class, UUID.fromString(version))).as("quien cambio los puntajes de " + version)
                    .isEqualTo(UUID.fromString(TEACHER));
        }
    }

    @Test
    @DisplayName("QA H-01: si al cerrarse el intento no hay ponderacion que aplicar, el historial dice por que")
    void aDeferredWeightingThatNoLongerAppliesIsLeftInTheHistory() throws Exception {
        final String original = compose(first);
        submissionOf(original);
        edit(original, TEACHER, challenge, items(versionsOf(original).get(0), "50", second, "50"))
                .andExpect(status().isOk());
        entityManager.flush();
        final UUID originalId = UUID.fromString(original);
        jdbc.update("UPDATE teoricos.contents SET points_sync_requested_by = ?, points_sync_requested_at = now() "
                + "WHERE id = ?", TEACHER, originalId);
        entityManager.clear();

        pointsSync.process(originalId);
        entityManager.flush();
        entityManager.clear();

        assertThat(contentRepository.findPointsSyncDue(TestOrganizations.PRIMARY, PageRequest.of(0, 10)))
                .doesNotContain(originalId);
        assertThat(jdbc.queryForObject("SELECT detail::text FROM teoricos.challenge_history "
                + "WHERE content_id = ? AND operation = 'EDIT_POINTS'", String.class, originalId))
                .as("no queda un recalculo registrado que nunca ocurre")
                .contains("\"discarded\":true").contains("\"reason\"");
        assertThat(pointsOf(original)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("100"));
    }

    @Test
    @DisplayName("QA H-01: una version anterior con otras preguntas conserva sus puntajes")
    void anEarlierVersionWithOtherQuestionsKeepsItsWeighting() throws Exception {
        final String original = compose(first);
        submissionOf(original);
        final String current = mapper.readTree(edit(original, TEACHER, challenge,
                        items(versionsOf(original).get(0), "50", second, "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content_id").asString();
        entityManager.flush();
        final List<Long> currentVersions = versionsOf(current);

        mockMvc.perform(put(PATH + "/" + current + "/points").headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(currentVersions.get(0), "20", currentVersions.get(1), "80")))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertThat(pointsOf(original)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("100"));
    }

    @Test
    @DisplayName("QA H-01: una version anterior con un intento abierto recibe la ponderacion cuando se cierra")
    void anEarlierVersionWithAnOpenAttemptGetsTheWeightingOnceItCloses() throws Exception {
        final String original = composeTwo();
        submissionOf(original);
        final List<Long> originalVersions = versionsOf(original);
        final String current = mapper.readTree(edit(original, TEACHER, challenge,
                        items(originalVersions.get(0), "50", originalVersions.get(1), "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content_id").asString();
        entityManager.flush();
        final List<Long> currentVersions = versionsOf(current);
        final UUID attempt = openAttemptOf(original);

        mockMvc.perform(put(PATH + "/" + current + "/points").headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(currentVersions.get(0), "20", currentVersions.get(1), "80")))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        final UUID originalId = UUID.fromString(original);

        assertThat(pointsOf(original)).as("con el intento abierto conserva sus puntajes")
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("50"), new BigDecimal("50"));
        assertThat(contentRepository.findPointsSyncDue(TestOrganizations.PRIMARY, PageRequest.of(0, 10)))
                .as("mientras el intento siga abierto el barrido no la toma").doesNotContain(originalId);

        jdbc.update("UPDATE teoricos.draft_attempt SET closed = true WHERE delivery_id = ?", attempt);
        assertThat(contentRepository.findPointsSyncDue(TestOrganizations.PRIMARY, PageRequest.of(0, 10)))
                .contains(originalId);
        pointsSync.process(originalId);
        entityManager.flush();
        entityManager.clear();

        assertThat(pointsOf(original)).as("al cerrarse recibe la ponderacion vigente")
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("20"), new BigDecimal("80"));
        assertThat(contentRepository.findPointsSyncDue(TestOrganizations.PRIMARY, PageRequest.of(0, 10)))
                .as("y no queda pendiente").doesNotContain(originalId);
    }

    @Test
    @DisplayName("QA H-01: editar directo una version anterior con marca pendiente la limpia y el barrido no la pisa")
    void editingPointsDirectlyOnAnEarlierVersionClearsItsPendingSync() throws Exception {
        final String original = composeTwo();
        submissionOf(original);
        final List<Long> originalVersions = versionsOf(original);
        final String current = mapper.readTree(edit(original, TEACHER, challenge,
                        items(originalVersions.get(0), "50", originalVersions.get(1), "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content_id").asString();
        entityManager.flush();
        final List<Long> currentVersions = versionsOf(current);
        final UUID attempt = openAttemptOf(original);

        mockMvc.perform(put(PATH + "/" + current + "/points").headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(currentVersions.get(0), "20", currentVersions.get(1), "80")))
                .andExpect(status().isOk());
        jdbc.update("UPDATE teoricos.draft_attempt SET closed = true WHERE delivery_id = ?", attempt);
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(put(PATH + "/" + original + "/points").headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(originalVersions.get(0), "35", originalVersions.get(1), "65")))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        final UUID originalId = UUID.fromString(original);

        assertThat(contentRepository.findPointsSyncDue(TestOrganizations.PRIMARY, PageRequest.of(0, 10)))
                .as("la edicion directa limpia la marca pendiente").doesNotContain(originalId);
        pointsSync.process(originalId);
        entityManager.flush();
        entityManager.clear();

        assertThat(pointsOf(original)).as("el barrido no sobrescribe la ponderacion editada")
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("35"), new BigDecimal("65"));
    }

    @Test
    @DisplayName("QA H-01: si una nueva ponderacion vigente alcanza en el momento a una version marcada, limpia su marca")
    void anImmediateEarlierSyncClearsAnExistingPendingMark() throws Exception {
        final String original = composeTwo();
        submissionOf(original);
        final List<Long> originalVersions = versionsOf(original);
        final String current = mapper.readTree(edit(original, TEACHER, challenge,
                        items(originalVersions.get(0), "50", originalVersions.get(1), "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("content_id").asString();
        entityManager.flush();
        final List<Long> currentVersions = versionsOf(current);
        final UUID attempt = openAttemptOf(original);

        mockMvc.perform(put(PATH + "/" + current + "/points").headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(currentVersions.get(0), "20", currentVersions.get(1), "80")))
                .andExpect(status().isOk());
        jdbc.update("UPDATE teoricos.draft_attempt SET closed = true WHERE delivery_id = ?", attempt);
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(put(PATH + "/" + current + "/points").headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pointsBody(currentVersions.get(0), "30", currentVersions.get(1), "70")))
                .andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();
        final UUID originalId = UUID.fromString(original);

        assertThat(contentRepository.findPointsSyncDue(TestOrganizations.PRIMARY, PageRequest.of(0, 10)))
                .as("al aplicarse en el momento no queda pendiente para el barrido").doesNotContain(originalId);
        pointsSync.process(originalId);
        entityManager.flush();
        entityManager.clear();

        assertThat(pointsOf(original)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("30"), new BigDecimal("70"));
        final List<String> details = jdbc.queryForList("SELECT detail::text FROM teoricos.challenge_history "
                + "WHERE content_id = ? AND operation = 'EDIT_POINTS'", String.class, originalId);
        assertThat(details).hasSize(1);
        assertThat(details.get(0)).doesNotContain("\"discarded\":true");
    }

    private String composeTwo() throws Exception {
        final String response = mockMvc.perform(post(PATH).headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(challenge, items(first, "50", second, "50"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        entityManager.flush();
        return mapper.readTree(response).get("content_id").asString();
    }

    private List<Long> versionsOf(final String contentId) {
        return jdbc.queryForList("SELECT item_version_id FROM teoricos.content_items WHERE content_id = ? "
                + "AND deleted_at IS NULL ORDER BY item_order", Long.class, UUID.fromString(contentId));
    }

    private List<BigDecimal> pointsOf(final String contentId) {
        return jdbc.queryForList("SELECT points FROM teoricos.content_items WHERE content_id = ? "
                + "AND deleted_at IS NULL ORDER BY item_order", BigDecimal.class, UUID.fromString(contentId));
    }

    private static String pointsBody(final Object... versionAndPoints) {
        final StringBuilder items = new StringBuilder();
        for (int i = 0; i < versionAndPoints.length; i += 2) {
            if (i > 0) {
                items.append(',');
            }
            items.append("{\"item_version_id\": %s, \"points\": %s}".formatted(versionAndPoints[i],
                    versionAndPoints[i + 1]));
        }
        return "{\"items\": [" + items + "]}";
    }

    @Test
    @DisplayName("D23 (D-B): la segunda correccion de la clave llega tambien a la copia que contesto la entrega")
    void aSecondKeyChangeReachesTheCopyOfTheFirstVersion() throws Exception {
        final String original = compose(first);
        submissionOf(original);
        final JsonNode answered = savedQuestion();
        final long answeredCopy = answered.get("item_id").asLong();
        final String second = editKey(original, answered, 1);
        final JsonNode current = savedQuestion();

        editKey(second, current, 0);
        entityManager.flush();
        entityManager.clear();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?",
                Integer.class, answeredCopy)).as("la copia de la entrega recibe las dos correcciones").isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT criterion FROM teoricos.item_versions WHERE item_id = ? "
                        + "ORDER BY version_number DESC LIMIT 1", String.class, answeredCopy))
                .as("la entrega se corrige con la clave vigente").contains("\"correct_index\":0")
                .doesNotContain("\"correct_index\":1");
    }

    @Test
    @DisplayName("D23 (D-B): con tres ediciones, la copia del medio sin intentos se saltea y la de la entrega se corrige")
    void aThirdKeyChangeSkipsTheMiddleCopyWithoutAttempts() throws Exception {
        final String original = compose(first);
        submissionOf(original);
        final long answeredCopy = savedQuestion().get("item_id").asLong();
        final String second = editKey(original, savedQuestion(), 1);
        final JsonNode middle = savedQuestion();
        final long middleCopy = middle.get("item_id").asLong();
        final String third = editKey(second, middle, 0);
        final int middleVersions = versionsOf(middleCopy);

        editKey(third, savedQuestion(), 1);
        entityManager.flush();
        entityManager.clear();

        assertThat(versionsOf(middleCopy)).as("la copia del medio no tiene intentos: no se toca")
                .isEqualTo(middleVersions);
        assertThat(versionsOf(answeredCopy)).as("la copia de la entrega recibe las tres correcciones").isEqualTo(4);
    }

    @Test
    @DisplayName("D23 (D-B): la cadena no sale del desafio: corregir uno no cambia la copia de otro que tiene entregas")
    void theChainDoesNotCrossToAnotherChallenge() throws Exception {
        final UUID other = UUID.randomUUID();
        final String foreign = composeIn(other, first);
        submissionOf(foreign);
        final long foreignCopy = questionOf(other).get("item_id").asLong();
        final long foreignVersion = questionOf(other).get("item_version_id").asLong();
        // Este desafio se compone con la copia del otro, que es del mismo profesor.
        final String original = composeIn(challenge, foreignVersion);
        submissionOf(original);

        editKey(original, savedQuestion(), 1);
        entityManager.flush();
        entityManager.clear();

        assertThat(versionsOf(foreignCopy)).as("la copia del otro desafio no cambia").isEqualTo(1);
    }

    @Test
    @DisplayName("D23: con un intento abierto no se admite cambiar el tipo de la copia anterior (409) y no cambia nada")
    void aTypeChangeWithAnOpenAttemptIsRejected() throws Exception {
        final String original = compose(first);
        openAttemptOf(original);
        final JsonNode saved = savedQuestion();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                typeChange(saved.get("item_id").asLong()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString(
                        "content.edit.type_change_with_open_attempts")));
        assertUntouched(original);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?",
                Integer.class, saved.get("item_id").asLong())).isEqualTo(1);
    }

    @Test
    @DisplayName("D23: la vista previa conjunta responde 409 al cambio de tipo con un intento abierto, como el PUT")
    void thePreviewRejectsATypeChangeWithAnOpenAttempt() throws Exception {
        final String original = compose(first);
        openAttemptOf(original);
        final JsonNode saved = savedQuestion();
        final long itemId = saved.get("item_id").asLong();

        mockMvc.perform(post(ITEMS_PREVIEW).headers(teacherHeaders(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[" + typeChange(itemId) + "]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString(
                        "content.edit.type_change_with_open_attempts")));
        mockMvc.perform(post(ITEMS_PREVIEW).headers(teacherHeaders(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[" + keyChange(itemId) + "]}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("D23: con un intento abierto si se admite corregir la clave sin cambiar el tipo")
    void aKeyChangeWithAnOpenAttemptKeepsTheType() throws Exception {
        final String original = compose(first);
        openAttemptOf(original);
        final JsonNode saved = savedQuestion();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                keyChange(saved.get("item_id").asLong())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("D23: solo con entregas (sin intentos abiertos) el cambio de tipo se recalcula como cualquier otro")
    void aTypeChangeWithOnlySubmissionsIsAccepted() throws Exception {
        final String original = compose(first);
        submissionOf(original);
        final JsonNode saved = savedQuestion();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                typeChange(saved.get("item_id").asLong())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("D23: sin entregas ni intentos no se toca la copia anterior, que se da de baja")
    void aKeyChangeWithoutAttemptsLeavesTheEarlierCopyAlone() throws Exception {
        final String original = compose(first);
        final JsonNode saved = savedQuestion();
        final long earlierCopy = saved.get("item_id").asLong();

        edit(original, TEACHER, challenge, items(saved.get("item_version_id").asLong(), "100"),
                keyChange(earlierCopy)).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?",
                Integer.class, earlierCopy)).isEqualTo(1);
    }

    @Test
    @DisplayName("Edicion: no se edita por el PUT una pregunta que no es del cuestionario")
    void aQuestionOutsideTheContentIsRejected() throws Exception {
        final String original = compose(first);
        final Long bankItem = itemRepository.findAll().stream()
                .filter(item -> item.getLatestVersion().getId().equals(second))
                .findFirst().orElseThrow().getId();

        edit(original, TEACHER, challenge, items(second, "100"), questionEdit(bankItem, "Otra"))
                .andExpect(status().isBadRequest());

        assertUntouched(original);
    }

    /** La unica pregunta del cuestionario vigente, como la lee el compositor para editarla. */
    private JsonNode savedQuestion() throws Exception {
        return questionOf(challenge);
    }

    /** La unica pregunta del cuestionario vigente de un desafio. */
    private JsonNode questionOf(final UUID challengeId) throws Exception {
        final String response = mockMvc.perform(get(PATH + "/by-challenge/" + challengeId)
                        .headers(teacherHeaders(TEACHER)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response).get("content").get("questions").get(0);
    }

    private int versionsOf(final long itemId) {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?",
                Integer.class, itemId);
    }

    /** El cambio de enunciado de una pregunta de opcion multiple, con sus opciones y su clave de siempre. */
    private static String questionEdit(final Long itemId, final String statement) {
        return """
                {"item_id": %d, "question": {"statement": "%s", "type": "MULTIPLE_CHOICE",
                 "payload": {"options": ["a", "b"]}, "criterion": {"correct_index": 0}}}
                """.formatted(itemId, statement);
    }

    /** La misma pregunta convertida en verdadero o falso, ya confirmado el recalculo. */
    private static String typeChange(final Long itemId) {
        return """
                {"item_id": %d, "question": {"statement": "Que es un puerto", "type": "TRUE_FALSE",
                 "payload": {}, "criterion": {"correct_value": true}, "recalculation_confirmed": true}}
                """.formatted(itemId);
    }

    /** El cambio de la clave de siempre (la primera opcion) a la segunda, ya confirmado el recalculo. */
    private static String keyChange(final Long itemId) {
        return keyTo(itemId, 1);
    }

    /** La clave pasa a la opcion indicada, ya confirmado el recalculo. */
    private static String keyTo(final Long itemId, final int correctIndex) {
        return """
                {"item_id": %d, "question": {"statement": "%s", "type": "MULTIPLE_CHOICE",
                 "payload": {"options": ["a", "b"]}, "criterion": {"correct_index": %d},
                 "recalculation_confirmed": true}}
                """.formatted(itemId, "Que es un puerto", correctIndex);
    }

    /**
     * Edita el cuestionario vigente cambiando la clave de su unica pregunta, como lo hace el compositor.
     *
     * @return el contenido nuevo
     */
    private String editKey(final String contentId, final JsonNode question, final int correctIndex)
            throws Exception {
        final String response = edit(contentId, TEACHER, challenge,
                items(question.get("item_version_id").asLong(), "100"),
                keyTo(question.get("item_id").asLong(), correctIndex))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        entityManager.flush();
        return mapper.readTree(response).get("content_id").asString();
    }

    private void assertUntouched(final String original) {
        entityManager.flush();
        entityManager.clear();
        assertThat(activeContents()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM teoricos.contents WHERE id = ?",
                Boolean.class, UUID.fromString(original))).isTrue();
    }

    private int activeContents() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.contents WHERE challenge_id = ? AND deleted_at IS NULL",
                Integer.class, challenge);
    }

    private ResultActions edit(final String contentId, final String teacher, final UUID challengeId,
                               final String items, final String... questionEdits) throws Exception {
        return mockMvc.perform(put(PATH + "/" + contentId).headers(teacherHeaders(teacher))
                .contentType(MediaType.APPLICATION_JSON)
                .content(editBody(challengeId, items, String.join(",", questionEdits))));
    }

    private String compose(final Long question) throws Exception {
        return composeIn(challenge, question);
    }

    private String composeIn(final UUID challengeId, final Long question) throws Exception {
        final String response = mockMvc.perform(post(PATH).headers(teacherHeaders(TEACHER))
                        .contentType(MediaType.APPLICATION_JSON).content(body(challengeId, items(question, "100"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        entityManager.flush();
        return mapper.readTree(response).get("content_id").asString();
    }

    private static String body(final UUID challengeId, final String items) {
        return "{\"challenge_id\": \"%s\", \"items\": [%s]}".formatted(challengeId, items);
    }

    /** El cuerpo de la edicion: el cuestionario completo y las preguntas guardadas que cambiaron. */
    private static String editBody(final UUID challengeId, final String items, final String questionEdits) {
        return "{\"content\": %s, \"question_edits\": [%s]}".formatted(body(challengeId, items), questionEdits);
    }

    /** Pares version/puntaje, en el orden en que se pasan. */
    private static String items(final Object... versionAndPoints) {
        final StringBuilder items = new StringBuilder();
        for (int i = 0; i < versionAndPoints.length; i += 2) {
            if (i > 0) {
                items.append(',');
            }
            items.append("{\"item_version_id\": %s, \"order\": %d, \"points\": %s}"
                    .formatted(versionAndPoints[i], i / 2 + 1, versionAndPoints[i + 1]));
        }
        return items.toString();
    }

    private static HttpHeaders teacherHeaders(final String teacher) {
        final HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER);
        headers.add(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER);
        headers.add(IdentityHeaders.USER_ID, teacher);
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        return headers;
    }

    private UUID openAttemptOf(final String contentId) {
        final Instant now = Instant.now();
        final UUID attempt = UUID.randomUUID();
        draftAttemptRepository.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attempt)
                .contentId(UUID.fromString(contentId)).studentId("alumno-edicion-put").createdAt(now).updatedAt(now)
                .build());
        return attempt;
    }

    /** Una entrega; por SQL porque la entidad trae su id asignado y JPA la toma como ya existente. */
    private void submissionOf(final String contentId) {
        jdbc.update("""
                INSERT INTO teoricos.evaluation (id, delivery_id, content_id, status, correction, created_at)
                VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', CURRENT_TIMESTAMP)
                """, UUID.randomUUID(), UUID.randomUUID(), UUID.fromString(contentId));
    }

    private Long questionOf(final String authorId, final String statement) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion(statement, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", now);
        final ItemEntity saved = itemRepository.save(item);
        entityManager.flush();
        return saved.getLatestVersion().getId();
    }
}
