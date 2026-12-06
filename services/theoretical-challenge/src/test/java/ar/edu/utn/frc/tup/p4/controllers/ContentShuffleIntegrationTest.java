package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU100: el profesor elige si las preguntas salen en orden aleatorio. Con la opcion, cada intento
 * sortea su orden la primera vez que el alumno lo lee y lo guarda, asi que al recargar ve el mismo
 * y cada reintento tiene el suyo. Sin la opcion, el alumno ve el orden del profesor. La nota no
 * depende del orden. Sobre H2, de punta a punta por HTTP.
 */
@SpringBootTest
class ContentShuffleIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final String OTHER_STUDENT = "d07c8c18-9d7e-5aa6-910a-0254de7be23f";
    /** Seis preguntas: con tantas, dos sorteos iguales seguidos son muy improbables. */
    private static final List<String> POINTS = List.of("20.00", "20.00", "15.00", "15.00", "15.00", "15.00");
    /** Mas intentos que esto sin ver un orden distinto no es mala suerte: es que no se sortea. */
    private static final int MAX_ATTEMPTS = 10;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    private MockMvc mvc;
    private String teacher;
    private final List<UUID> challenges = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();
    /** Las versiones del banco, en el orden en el que se crearon. */
    private final List<Long> bank = new ArrayList<>();
    private final List<Long> bankItems = new ArrayList<>();
    private final Map<UUID, String> owners = new HashMap<>();

    /** Seis preguntas de verdadero o falso del banco; todas tienen como respuesta correcta true. */
    @BeforeEach
    void aTeacherWithSixQuestions() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        for (int i = 0; i < POINTS.size(); i++) {
            bank.add(trueFalse("Afirmacion " + i));
        }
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
        for (final Long itemId : bankItems) {
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("HU100 CA1: el compositor guarda la opcion y el listado y la vista del profesor la devuelven")
    void theComposerOffersTheOption() throws Exception {
        final UUID shuffled = compose(true);
        mvc.perform(asTeacher(get(BASE + "/contents/" + shuffled + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shuffle_questions").value(true));
        mvc.perform(asTeacher(get(BASE + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].content_id").value(shuffled.toString()))
                .andExpect(jsonPath("$.items[0].shuffle_questions").value(true));

        final UUID fixed = composeWithout();
        mvc.perform(asTeacher(get(BASE + "/contents/" + fixed + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shuffle_questions").value(false));
    }

    @Test
    @DisplayName("show_correction: el compositor guarda la opcion y la vista del profesor la devuelve; por defecto true")
    void theComposerOffersTheCorrectionSwitch() throws Exception {
        final UUID hidden = composeWith("\"show_correction\": false, ");
        mvc.perform(asTeacher(get(BASE + "/contents/" + hidden + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.show_correction").value(false));

        final UUID byDefault = composeWithout();
        mvc.perform(asTeacher(get(BASE + "/contents/" + byDefault + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.show_correction").value(true));
    }

    @Test
    @DisplayName("HU100 CA2 y escenario 1: dos alumnos abren el cuestionario y cada intento ve y guarda su orden")
    void eachAttemptSeesAndKeepsItsOwnOrder() throws Exception {
        final UUID contentId = compose(true);
        final Set<Long> versions = new HashSet<>(teacherOrder(contentId));
        final Set<List<Long>> seen = new HashSet<>();

        for (int i = 0; i < MAX_ATTEMPTS && seen.size() < 2; i++) {
            final UUID attempt = open(challengeOf(contentId), i % 2 == 0 ? STUDENT : OTHER_STUDENT);
            final List<Long> order = orderOf(attempt);
            assertThat(new HashSet<>(order)).as("ve todas las preguntas, una vez cada una").isEqualTo(versions);
            assertThat(order).hasSize(versions.size());
            assertThat(orderIsSaved(attempt)).as("el orden queda guardado con el intento").isTrue();
            seen.add(order);
        }

        assertThat(seen).as("cada intento sortea su propio orden").hasSize(2);
    }

    @Test
    @DisplayName("HU100 CA2 y escenario 2: el alumno recarga la pagina y ve el mismo orden")
    void reloadingShowsTheSameOrder() throws Exception {
        final UUID contentId = compose(true);
        final UUID attempt = open(challengeOf(contentId), STUDENT);
        final List<Long> first = orderOf(attempt);

        assertThat(orderOf(attempt)).isEqualTo(first);
        assertThat(orderOf(attempt)).isEqualTo(first);
    }

    @Test
    @DisplayName("HU100 CA4 y escenario 3: sin la opcion el alumno ve el orden del profesor y no se guarda ningun sorteo")
    void withoutTheOptionTheStudentSeesTheTeacherOrder() throws Exception {
        final UUID contentId = composeWithout();
        final List<Long> teacherOrder = teacherOrder(contentId);

        for (final String student : List.of(STUDENT, OTHER_STUDENT)) {
            final UUID attempt = open(challengeOf(contentId), student);
            assertThat(orderOf(attempt)).isEqualTo(teacherOrder);
            assertThat(orderIsSaved(attempt)).isFalse();
        }
    }

    @Test
    @DisplayName("HU100 CA3: con las mismas respuestas en dos ordenes distintos, la nota es la misma")
    void theGradeDoesNotDependOnTheOrder() throws Exception {
        final UUID contentId = compose(true);
        final UUID challenge = challengeOf(contentId);
        final List<Long> teacherOrder = teacherOrder(contentId);
        final UUID first = open(challenge, STUDENT);
        UUID second = open(challenge, STUDENT);
        for (int i = 0; i < MAX_ATTEMPTS && orderOf(second).equals(orderOf(first)); i++) {
            second = open(challenge, STUDENT);
        }
        assertThat(orderOf(second)).as("los dos intentos tienen ordenes distintos").isNotEqualTo(orderOf(first));

        // Las tres primeras del profesor bien (20 + 20 + 15) y las otras tres mal.
        final String answers = IntStream.range(0, teacherOrder.size())
                .mapToObj(i -> "{\"item_version_id\": %s, \"response\": {\"value\": %s}}"
                        .formatted(teacherOrder.get(i), i < 3))
                .collect(Collectors.joining(",", "{\"answers\": [", "]}"));
        final BigDecimal gradeOfFirst = submit(first, answers);
        final BigDecimal gradeOfSecond = submit(second, answers);

        assertThat(gradeOfFirst).isEqualByComparingTo("55.00");
        assertThat(gradeOfSecond).isEqualByComparingTo(gradeOfFirst);
    }

    private BigDecimal submit(final UUID attempt, final String answers) throws Exception {
        mvc.perform(asStudent(put(attemptPath(attempt, "/draft")), STUDENT)
                        .contentType(MediaType.APPLICATION_JSON).content(answers))
                .andExpect(status().isOk());
        final String body = mvc.perform(asStudent(post(attemptPath(attempt, "/submit")), STUDENT))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return jsonMapper.readTree(body).get("grade").decimalValue();
    }

    /**
     * Compone el contenido con las preguntas en el orden inverso al del banco, para que el orden del
     * profesor no coincida con el de los identificadores.
     */
    private UUID compose(final boolean shuffle) throws Exception {
        return composeWith("\"shuffle_questions\": " + shuffle + ", ");
    }

    private UUID composeWithout() throws Exception {
        return composeWith("");
    }

    private UUID composeWith(final String option) throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        final String questions = IntStream.range(0, bank.size())
                .mapToObj(i -> "{\"item_version_id\": %s, \"order\": %d, \"points\": %s}"
                        .formatted(bank.get(bank.size() - 1 - i), i + 1, POINTS.get(i)))
                .collect(Collectors.joining(","));
        final String created = mvc.perform(asTeacher(post(BASE + "/contents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\": \"%s\", %s\"items\": [%s]}".formatted(challenge, option, questions))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(jsonMapper.readTree(created).get("content_id").asString());
    }

    /** Las copias del contenido en el orden con el que compuso el profesor. */
    private List<Long> teacherOrder(final UUID contentId) {
        return IntStream.range(0, bank.size())
                .mapToObj(i -> ComposedCopies.versionIn(jdbc, contentId, bank.get(bank.size() - 1 - i)))
                .toList();
    }

    private List<Long> orderOf(final UUID attempt) throws Exception {
        final String body = mvc.perform(asStudent(get(attemptPath(attempt, "/student-view")), owners.get(attempt)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        final List<Long> order = new ArrayList<>();
        for (final JsonNode question : jsonMapper.readTree(body).get("questions")) {
            order.add(question.get("item_version_id").asLong());
        }
        return order;
    }

    private boolean orderIsSaved(final UUID attempt) {
        final Integer saved = jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.draft_attempt "
                + "WHERE delivery_id = ? AND question_order IS NOT NULL", Integer.class, attempt);
        return saved != null && saved == 1;
    }

    private UUID challengeOf(final UUID contentId) {
        return UUID.fromString(jdbc.queryForObject(
                "SELECT CAST(challenge_id AS VARCHAR) FROM teoricos.contents WHERE id = CAST(? AS UUID)",
                String.class, contentId.toString()));
    }

    private Long trueFalse(final String statement) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, Instant.now());
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
        final ItemEntity saved = items.save(item);
        bankItems.add(saved.getId());
        return saved.getLatestVersion().getId();
    }

    /** El motor abre el intento para el alumno; despues el intento se lee con la identidad de su dueno. */
    private UUID open(final UUID challenge, final String student) throws Exception {
        final UUID attempt = UUID.randomUUID();
        attempts.add(attempt);
        owners.put(attempt, student);
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attempt, challenge, student)))
                .andExpect(status().isCreated());
        return attempt;
    }

    private static String attemptPath(final UUID attempt, final String suffix) {
        return BASE + "/attempts/" + attempt + suffix;
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request,
                                                           final String student) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, student).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}
