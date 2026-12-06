package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Edicion del cuestionario: la lectura por desafio devuelve el contenido vigente tal como se guardo
 * y cuenta sus intentos abiertos y sus entregas, que siguen con su version si se edita.
 *
 * <p>De punta a punta, con el composer real: lo que importa es que los conteos sigan a los borradores y a
 * las entregas de todas las versiones, y que otro profesor no pueda leer las claves.</p>
 */
@SpringBootTest
@Transactional
class ContentEditReadTest {

    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final String TEACHER = "60000000-0000-4000-8000-000000000003";
    private static final String ANOTHER_TEACHER = "60000000-0000-4000-8000-000000000004";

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
    private Long question;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        challenge = UUID.randomUUID();
        question = questionOf(TEACHER);
    }

    @Test
    @DisplayName("Edicion: un cuestionario sin intentos se lee tal como se guardo y sin intentos")
    void aQuizWithoutAttemptsIsReadAsSavedAndEditable() throws Exception {
        compose();

        read(TEACHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(challenge.toString()))
                .andExpect(jsonPath("$.open_attempts").value(0))
                .andExpect(jsonPath("$.submitted_attempts").value(0))
                .andExpect(jsonPath("$.content.questions.length()").value(1))
                .andExpect(jsonPath("$.content.questions[0].statement").value("Que es un puerto"))
                .andExpect(jsonPath("$.content.questions[0].points").value(100.00))
                .andExpect(jsonPath("$.content.questions[0].item_id").isNumber())
                .andExpect(jsonPath("$.content.quiz_mode").value("STANDARD"));
    }

    @Test
    @DisplayName("Edicion: una pregunta del cuestionario ya editada se lee en su ultima version, no en la compuesta")
    void anEditedCopyIsReadInItsLatestVersion() throws Exception {
        final String contentId = compose();
        final Long copyId = jdbc.queryForObject("SELECT v.item_id FROM teoricos.content_items ci "
                + "JOIN teoricos.item_versions v ON v.id = ci.item_version_id WHERE ci.content_id = ?",
                Long.class, UUID.fromString(contentId));
        final ItemEntity copy = itemRepository.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(
                copyId, TestOrganizations.PRIMARY, TEACHER).orElseThrow();
        copy.addVersion("Que es un puerto TCP", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", Instant.now());
        final Long latest = itemRepository.saveAndFlush(copy).getLatestVersion().getId();

        read(TEACHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.questions[0].statement").value("Que es un puerto TCP"))
                .andExpect(jsonPath("$.content.questions[0].item_version_id").value(latest))
                .andExpect(jsonPath("$.content.questions[0].item_id").value(copyId));
    }

    @Test
    @DisplayName("Edicion: un intento abierto se cuenta como abierto")
    void anOpenAttemptIsCounted() throws Exception {
        final String contentId = compose();
        openAttemptOf(contentId, false);

        read(TEACHER).andExpect(status().isOk()).andExpect(jsonPath("$.open_attempts").value(1))
                .andExpect(jsonPath("$.submitted_attempts").value(0));
    }

    @Test
    @DisplayName("Edicion: una entrega se cuenta como entregada")
    void aSubmissionIsCounted() throws Exception {
        final String contentId = compose();
        submissionOf(contentId, false);

        read(TEACHER).andExpect(status().isOk()).andExpect(jsonPath("$.open_attempts").value(0))
                .andExpect(jsonPath("$.submitted_attempts").value(1));
    }

    @Test
    @DisplayName("Edicion (HU20): un intento y una entrega dados de baja no se cuentan")
    void deletedAttemptsAreNotCounted() throws Exception {
        final String contentId = compose();
        openAttemptOf(contentId, true);
        submissionOf(contentId, true);

        read(TEACHER).andExpect(status().isOk()).andExpect(jsonPath("$.open_attempts").value(0))
                .andExpect(jsonPath("$.submitted_attempts").value(0));
    }

    @Test
    @DisplayName("Edicion: los intentos de una version anterior del cuestionario tambien se cuentan")
    void attemptsOfAnEarlierVersionAreCounted() throws Exception {
        final String first = compose();
        openAttemptOf(first, false);
        compose();

        read(TEACHER).andExpect(status().isOk()).andExpect(jsonPath("$.open_attempts").value(1));
    }

    @Test
    @DisplayName("Edicion: un desafio sin cuestionario da 404")
    void aChallengeWithoutQuizAnswers404() throws Exception {
        read(TEACHER).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Edicion / HU18-CA3: otro profesor recibe 404 y no ve las claves")
    void anotherTeacherIsForbidden() throws Exception {
        compose();

        read(ANOTHER_TEACHER).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Edicion / HU18-CA3: un alumno recibe 403")
    void aStudentIsForbidden() throws Exception {
        compose();

        mockMvc.perform(get(PATH + "/by-challenge/" + challenge)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "60000000-0000-4000-8000-000000000005")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Edicion / HU18: sin identidad del gateway es 401")
    void withoutIdentityIsUnauthorized() throws Exception {
        mockMvc.perform(get(PATH + "/by-challenge/" + challenge)).andExpect(status().isUnauthorized());
    }

    private ResultActions read(final String teacher) throws Exception {
        return mockMvc.perform(get(PATH + "/by-challenge/" + challenge)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR"));
    }

    private String compose() throws Exception {
        final String body = mockMvc.perform(post(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\": \"%s\", \"items\": [{\"item_version_id\": %s, \"order\": 1, \"points\": 100}]}"
                                .formatted(challenge, question)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        entityManager.flush();
        return mapper.readTree(body).get("content_id").asString();
    }

    private void openAttemptOf(final String contentId, final boolean deleted) {
        final Instant now = Instant.now();
        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(UUID.randomUUID())
                .contentId(UUID.fromString(contentId)).studentId("alumno-edicion").createdAt(now).updatedAt(now)
                .build();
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
