package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionEdit;
import ar.edu.utn.frc.tup.p4.dtos.contents.EditContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.TeacherContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.UpdateContentPointsRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository.OriginCount;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.ContentEditor;
import ar.edu.utn.frc.tup.p4.services.ContentPointsEditor;
import ar.edu.utn.frc.tup.p4.services.ContentReader;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bolsa de preguntas de punta a punta sobre H2: una fija de 40 y una bolsa de 3 verdadero/falso de 30
 * de la que cada intento recibe 2. El motor abre el intento, el alumno ve solo lo que le toco, el
 * borrador no acepta respuestas a las que no le tocaron y la nota es sobre lo recibido.
 */
@SpringBootTest
class QuestionPoolFlowIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000151");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    /** HU112: el authz-starter exige que la identidad del gateway sea un UUID; con "151" la vista da 403. */
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final BigDecimal FORTY = new BigDecimal("40.00");
    private static final BigDecimal THIRTY = new BigDecimal("30.00");
    private static final BigDecimal HUNDRED = new BigDecimal("100.00");
    /** Reparto equitativo: la regla 1 da 1 pregunta, la menos recibida. */
    private static final DrawRuleRequest BALANCED_ONE = new DrawRuleRequest(1, 1, DistributionMode.BALANCED);

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AttemptDrawnItemRepository drawnItems;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ContentReader reader;

    @Autowired
    private ContentPointsEditor pointsEditor;

    @Autowired
    private ContentEditor editor;

    @Autowired
    private ItemService itemService;

    @Test
    @DisplayName("Bolsa de preguntas: question_edits puede pasar una candidata a abierta; el contenido queda DEFERRED")
    void cue03QuestionEditsCanMakeAPoolOpen() throws Exception {
        final TeacherContentResponse view = deferredPool();
        final var member = view.questions().get(1);
        final Long copy = jdbc.queryForObject("select item_id from teoricos.item_versions where id = ?",
                Long.class, member.itemVersionId());
        final var content = request(view.questions().stream().map(question -> new ContentItemRequest(
                question.itemVersionId(), view.questions().indexOf(question) + 1, question.points(), question.drawRule())).toList(),
                view.drawRules());
        final ComposedContentResponse edited = editor.edit(TestOrganizations.PRIMARY, teacher, contentId,
                new EditContentRequest(content, List.of(new QuestionEdit(copy, manualQuestion()))));

        assertThat(edited.correction()).isEqualTo(CorrectionMode.DEFERRED);
        assertThat(reader.teacher(teacher, edited.contentId()).questions().get(1).type()).isEqualTo("OPEN_ANSWER");
    }

    @Test
    @DisplayName("Bolsa de preguntas: editar directamente una copia sorteable a abierta no se rechaza")
    void cue03DirectPoolCopyCanBecomeOpen() throws Exception {
        final var member = deferredPool().questions().get(1);
        final Long copy = jdbc.queryForObject("select item_id from teoricos.item_versions where id = ?",
                Long.class, member.itemVersionId());

        assertThatCode(() -> itemService.updateItem(TestOrganizations.PRIMARY, copy, manualQuestion(), teacher))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Bolsa de preguntas: una abierta puede ir dentro de la regla; componer da 200 y el contenido queda DEFERRED")
    void anOpenQuestionCanBeInAPool() throws Exception {
        final Instant now = Instant.now();
        final ItemEntity open = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        open.addVersion("Explicar el polimorfismo", ItemType.OPEN_ANSWER, "{}", "{}", now);
        final ItemEntity saved = items.saveAndFlush(open);
        createdItems.add(saved.getId());
        final List<Long> bank = List.of(trueFalseItem(), saved.getLatestVersion().getId(), trueFalseItem(), trueFalseItem());

        final ComposedContentResponse composed = composer.compose(TestOrganizations.PRIMARY, teacher, request(List.of(
                new ContentItemRequest(bank.get(0), 1, FORTY),
                new ContentItemRequest(bank.get(1), 2, THIRTY, 1),
                new ContentItemRequest(bank.get(2), 3, THIRTY, 1),
                new ContentItemRequest(bank.get(3), 4, THIRTY, 1)), List.of(new DrawRuleRequest(1, 2))));
        contentId = composed.contentId();

        assertThat(composed.correction()).isEqualTo(CorrectionMode.DEFERRED);
        assertThat(reader.teacher(teacher, contentId).questions()).extracting(TeacherContentResponse.Question::type)
                .contains("OPEN_ANSWER");
    }

    private TeacherContentResponse deferredPool() throws Exception {
        final Instant now = Instant.now();
        final ItemEntity fixed = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        fixed.addVersion("Explicar", ItemType.OPEN_ANSWER, "{}", "{}", now);
        final ItemEntity saved = items.saveAndFlush(fixed);
        createdItems.add(saved.getId());
        final List<Long> bank = List.of(saved.getLatestVersion().getId(), trueFalseItem(), trueFalseItem(), trueFalseItem());
        contentId = composer.compose(TestOrganizations.PRIMARY, teacher, request(List.of(
                new ContentItemRequest(bank.get(0), 1, FORTY),
                new ContentItemRequest(bank.get(1), 2, THIRTY, 1),
                new ContentItemRequest(bank.get(2), 3, THIRTY, 1),
                new ContentItemRequest(bank.get(3), 4, THIRTY, 1)), List.of(new DrawRuleRequest(1, 2)))).contentId();
        return reader.teacher(teacher, contentId);
    }

    private ItemRequestDto manualQuestion() {
        return ItemRequestDto.builder().statement("Explicar la respuesta")
                .type(ItemType.OPEN_ANSWER).payload(mapper.readTree("{}"))
                .criterion(mapper.readTree("{}")).recalculationConfirmed(true).build();
    }

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    private MockMvc mvc;
    private String teacher;
    private UUID challengeId;
    private UUID attemptId;
    private UUID contentId;
    private final List<Long> createdItems = new ArrayList<>();
    /** HU50: la version del banco elegida al componer, y la de su copia en el contenido. */
    private final Map<Long, Long> copies = new HashMap<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        challengeId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.attempt_drawn_items WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?)",
                attemptId.toString(), challengeId.toString());
        // Reparto equitativo: los tests que abren varias entradas dejan sorteos y borradores de mas intentos.
        jdbc.update("DELETE FROM teoricos.attempt_drawn_items WHERE content_item_id IN (SELECT ci.id FROM "
                + "teoricos.content_items ci JOIN teoricos.contents c ON c.id = ci.content_id WHERE c.challenge_id = ?)",
                challengeId);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
        jdbc.update("DELETE FROM teoricos.content_draw_rules WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challengeId);
        for (final Long itemId : createdItems) {
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("El alumno recibe la fija y 2 de la bolsa, solo puede responder esas y la nota es sobre lo recibido")
    void anAttemptReceivesTheFixedAndTwoOfThePool() throws Exception {
        final List<Long> bank = composePool();
        openAttempt();

        final Set<Long> shown = shownVersions(studentView());
        assertThat(shown).hasSize(3).contains(copies.get(bank.getFirst()));
        assertThat(drawnRows()).isEqualTo(3);
        assertThat(shownVersions(studentView())).as("releer la vista no vuelve a sortear").isEqualTo(shown);

        final Long notReceived = bank.stream().map(copies::get).filter(version -> !shown.contains(version))
                .findFirst().orElseThrow();
        mvc.perform(asStudent(put(BASE + "/attempts/" + attemptId + "/draft"))
                        .contentType(MediaType.APPLICATION_JSON).content(draftOf(Set.of(notReceived))))
                .andExpect(status().is4xxClientError());

        mvc.perform(asStudent(put(BASE + "/attempts/" + attemptId + "/draft"))
                        .contentType(MediaType.APPLICATION_JSON).content(draftOf(shown)))
                .andExpect(status().isOk());
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(100.00));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.evaluation_item WHERE evaluation_id IN "
                        + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", Integer.class, attemptId))
                .as("el detalle es de las preguntas recibidas").isEqualTo(3);
    }

    @Test
    @DisplayName("La vista del profesor trae las reglas y la regla de cada pregunta de la bolsa")
    void theTeacherSeesTheRules() throws Exception {
        final List<Long> bank = composePool();

        final TeacherContentResponse view = reader.teacher(teacher, contentId);

        assertThat(view.drawRules()).containsExactly(new DrawRuleRequest(1, 2, DistributionMode.RANDOM));
        final Map<Long, Integer> ruleOf = view.questions().stream().filter(question -> question.drawRule() != null)
                .collect(Collectors.toMap(TeacherContentResponse.Question::itemVersionId,
                        TeacherContentResponse.Question::drawRule));
        assertThat(ruleOf).containsOnlyKeys(copies.get(bank.get(1)), copies.get(bank.get(2)), copies.get(bank.get(3)));
    }

    @Test
    @DisplayName("Si lo que recibe cada intento no suma 100, la composicion se rechaza")
    void aPoolThatDoesNotSumAHundred_isRejected() throws Exception {
        final List<Long> bank = List.of(trueFalseItem(), trueFalseItem(), trueFalseItem());

        assertThatThrownBy(() -> composer.compose(TestOrganizations.PRIMARY, teacher, request(List.of(
                        new ContentItemRequest(bank.get(0), 1, FORTY),
                        new ContentItemRequest(bank.get(1), 2, THIRTY, 1),
                        new ContentItemRequest(bank.get(2), 3, THIRTY, 1)), List.of(new DrawRuleRequest(1, 1)))))
                .isInstanceOf(TheoryException.class)
                .extracting(ex -> ((TheoryException) ex).code())
                .isEqualTo(TheoryErrorCode.THEORY_CONTENT_POINTS_TOTAL_MISMATCH);
    }

    @Test
    @DisplayName("Los puntajes de un contenido con bolsa no se editan sueltos: se recompone")
    void thePointsOfAPooledContentAreNotEditedAlone() throws Exception {
        composePool();

        assertThatThrownBy(() -> pointsEditor.updatePoints(teacher, contentId,
                new UpdateContentPointsRequest(List.of())))
                .isInstanceOf(TheoryException.class)
                .extracting(ex -> ((TheoryException) ex).code())
                .isEqualTo(TheoryErrorCode.THEORY_CONTENT_DRAW_RULE_INVALID);
    }

    @Test
    @DisplayName("Reparto equitativo: 10 entradas a una regla equitativa de 2 preguntas dan 5/5, y la vista del profesor trae el modo")
    void aBalancedRule_splitsTheEntriesEvenly() throws Exception {
        final List<Long> bank = List.of(trueFalseItem(), trueFalseItem());
        contentId = composer.compose(TestOrganizations.PRIMARY, teacher, request(List.of(
                new ContentItemRequest(bank.get(0), 1, HUNDRED, 1),
                new ContentItemRequest(bank.get(1), 2, HUNDRED, 1)), List.of(BALANCED_ONE))).contentId();

        openEntries(10);

        assertThat(receivedByOrigin().values()).containsExactly(5L, 5L);
        assertThat(reader.teacher(teacher, contentId).drawRules())
                .containsExactly(new DrawRuleRequest(1, 1, DistributionMode.BALANCED));
    }

    @Test
    @DisplayName("Reparto equitativo: una pregunta agregada al recomponer arranca con el conteo de las que estaban")
    void aQuestionAddedLater_startsAtTheCountOfTheOthers() throws Exception {
        final List<Long> bank = List.of(trueFalseItem(), trueFalseItem(), trueFalseItem());
        composer.compose(TestOrganizations.PRIMARY, teacher, request(List.of(
                new ContentItemRequest(bank.get(0), 1, HUNDRED, 1),
                new ContentItemRequest(bank.get(1), 2, HUNDRED, 1)), List.of(BALANCED_ONE)));
        openEntries(4);

        composer.compose(TestOrganizations.PRIMARY, teacher, request(List.of(
                new ContentItemRequest(bank.get(0), 1, HUNDRED, 1),
                new ContentItemRequest(bank.get(1), 2, HUNDRED, 1),
                new ContentItemRequest(bank.get(2), 3, HUNDRED, 1)), List.of(BALANCED_ONE)));
        openEntries(3);

        // Sin el conteo inicial, la nueva se llevaria las 3 entradas: 2, 2 y 3.
        assertThat(receivedByOrigin().values()).containsExactlyInAnyOrder(3L, 3L, 1L);
    }

    /** Reparto equitativo: abre entradas de alumnos distintos sobre el contenido vigente del desafio. */
    private void openEntries(final int count) throws Exception {
        for (int entry = 0; entry < count; entry++) {
            openAttempt(UUID.randomUUID(), UUID.randomUUID().toString());
        }
    }

    private Map<Long, Long> receivedByOrigin() {
        return drawnItems.countReceivedByOrigin(challengeId).stream()
                .collect(Collectors.toMap(OriginCount::originItemId, OriginCount::received));
    }

    /**
     * Una fija de 40 y tres de 30 en la regla 1, que sortea 2.
     *
     * @return las versiones del banco: la fija primero
     */
    private List<Long> composePool() throws Exception {
        final List<Long> bank = List.of(trueFalseItem(), trueFalseItem(), trueFalseItem(), trueFalseItem());
        contentId = composer.compose(TestOrganizations.PRIMARY, teacher, request(List.of(
                new ContentItemRequest(bank.get(0), 1, FORTY),
                new ContentItemRequest(bank.get(1), 2, THIRTY, 1),
                new ContentItemRequest(bank.get(2), 3, THIRTY, 1),
                new ContentItemRequest(bank.get(3), 4, THIRTY, 1)), List.of(new DrawRuleRequest(1, 2)))).contentId();
        bank.forEach(version -> copies.put(version, ComposedCopies.versionIn(jdbc, contentId, version)));
        return bank;
    }

    private ComposeContentRequest request(final List<ContentItemRequest> questions, final List<DrawRuleRequest> rules) {
        return new ComposeContentRequest(challengeId, questions, null, null, null, null, null, null, null, rules, null);
    }

    private long trueFalseItem() {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode " + UUID.randomUUID(), ItemType.TRUE_FALSE, "{}",
                "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        createdItems.add(saved.getId());
        return saved.getLatestVersion().getId();
    }

    private void openAttempt() throws Exception {
        openAttempt(attemptId, STUDENT);
    }

    private void openAttempt(final UUID attempt, final String student) throws Exception {
        mvc.perform(TestOrganizations.withCorrectionRequestScope(
                        TestOrganizations.withPrimaryScope(post(BASE + "/attempts")))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attempt, challengeId, student)))
                .andExpect(status().isCreated());
    }

    private JsonNode studentView() throws Exception {
        return mapper.readTree(mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static Set<Long> shownVersions(final JsonNode view) {
        final Set<Long> shown = new LinkedHashSet<>();
        view.path("questions").forEach(question -> shown.add(question.path("item_version_id").asLong()));
        return shown;
    }

    private static String draftOf(final Set<Long> versions) {
        return versions.stream().map("{\"item_version_id\": %d, \"response\": {\"value\": true}}"::formatted)
                .collect(Collectors.joining(",", "{\"answers\": [", "]}"));
    }

    private Integer drawnRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.attempt_drawn_items WHERE delivery_id = ?",
                Integer.class, attemptId);
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}
