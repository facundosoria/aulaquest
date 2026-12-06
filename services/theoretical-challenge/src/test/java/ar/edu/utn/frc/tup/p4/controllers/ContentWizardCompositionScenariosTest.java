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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU78 (#7231) - Los escenarios BDD y los CA de la composicion de un cuestionario del mago, de
 * punta a punta por HTTP, como los usa el front.
 *
 * <p>Cada rechazo se prueba entero: 422, el mensaje con la pregunta y la regla, y que no quedo
 * nada guardado (ni el contenido, ni el reclamo del desafio, ni el aviso al motor, ni una copia
 * de las preguntas). Las reglas una por una estan en {@code WizardQuizRulesTest}.</p>
 */
@SpringBootTest
class ContentWizardCompositionScenariosTest {

    private static final String CONTENTS = "/api/theoretical-challenge/contents";
    private static final String FOUR_OPTIONS = "{\"options\":[\"Congela el reloj\",\"Suma puntos\","
            + "\"Saca una opcion\",\"Mezcla las opciones\"]}";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ItemRepository items;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String teacher;
    private UUID challenge;
    private final List<Long> created = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        challenge = UUID.randomUUID();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        for (final Long itemId : created) {
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("HU78 Escenario 1 / CA1: cinco preguntas que cumplen las reglas se componen en modo mago con 201")
    void scenario1AValidWizardCompositionIsCreated() throws Exception {
        final List<Long> versions = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            versions.add(question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"correct_index\":" + (i % 4) + "}"));
        }

        compose("WIZARD", versions)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quiz_mode").value("WIZARD"))
                .andExpect(jsonPath("$.correction").value("IMMEDIATE"))
                .andExpect(jsonPath("$.total_points").value(100.00));

        assertEquals(1, rows("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ? AND quiz_mode = 'WIZARD'"));
    }

    @Test
    @DisplayName("HU78 Escenario 2 / CA2: una pregunta de verdadero/falso rechaza con 422 nombrandola y no crea nada")
    void scenario2ATrueFalseQuestionIsRejected() throws Exception {
        final long valid = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"correct_index\":0}");
        final long trueFalse = question(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}");

        assertRejectedAndNothingStored(compose("WIZARD", List.of(valid, trueFalse)),
                "items[1]: content.wizard.multiple_choice_only; item_version_id: " + trueFalse);
    }

    @Test
    @DisplayName("HU78 Escenario 3 / CA3: una pregunta con menos de 4 opciones rechaza con 422 y no crea nada")
    void scenario3AQuestionWithFewerThanFourOptionsIsRejected() throws Exception {
        final long threeOptions = question(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\",\"c\"]}",
                "{\"correct_index\":0}");

        assertRejectedAndNothingStored(compose("WIZARD", List.of(threeOptions)),
                "items[0]: content.wizard.min_options; item_version_id: " + threeOptions);
    }

    @Test
    @DisplayName("HU78 Escenario 4 / CA3: una pregunta con dos respuestas correctas rechaza con 422 y no crea nada")
    void scenario4AQuestionWithTwoRightAnswersIsRejected() throws Exception {
        final long twoRight = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS,
                "{\"correct_index\":0,\"correct_indexes\":[0,2],\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"}}");

        assertRejectedAndNothingStored(compose("WIZARD", List.of(twoRight)),
                "items[0]: content.wizard.single_correct; item_version_id: " + twoRight);
    }

    @Test
    @DisplayName("HU78 Escenario 5 / CA3: una pregunta con penalizacion rechaza con 422 y no crea nada")
    void scenario5AQuestionWithPenaltyIsRejected() throws Exception {
        final long penalty = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS,
                "{\"correct_index\":1,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":-100}}");

        assertRejectedAndNothingStored(compose("WIZARD", List.of(penalty)),
                "items[0]: content.wizard.penalty_not_allowed; item_version_id: " + penalty);
    }

    /**
     * CA4: las mismas preguntas que el mago rechaza siguen sirviendo para un cuestionario comun,
     * con el modo explicito o sin enviarlo.
     */
    @Test
    @DisplayName("HU78 CA4: un cuestionario comun acepta lo que el mago rechaza, igual que antes")
    void ca4AStandardQuizStillAcceptsEveryQuestion() throws Exception {
        final List<Long> rejectedByTheWizard = List.of(
                question(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}"),
                question(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}"),
                question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS,
                        "{\"correct_index\":1,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":-100}}"),
                question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"weights\":[50,50,0,0]}"));

        compose(null, rejectedByTheWizard)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quiz_mode").value("STANDARD"));
        compose("STANDARD", rejectedByTheWizard)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quiz_mode").value("STANDARD"));
    }

    @Test
    @DisplayName("HU78: un quiz_mode desconocido rechaza con 422 nombrando el campo y no crea nada")
    void anUnknownQuizModeIsRejected() throws Exception {
        final long valid = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"correct_index\":0}");

        assertRejectedAndNothingStored(compose("MAGO", List.of(valid)), "quiz_mode: content.quiz_mode.invalid");
    }

    /**
     * Un {@code quiz_mode} que no es texto. Jackson convierte un numero o un booleano en texto
     * ({@code "5"}, {@code "true"}), que no es ningun modo: 422 con el campo, como cualquier modo
     * desconocido. Ningun valor que no sea texto puede terminar aceptado como {@code WIZARD}.
     *
     * @param raw el valor JSON crudo de quiz_mode
     */
    @ParameterizedTest(name = "quiz_mode {0}")
    @ValueSource(strings = {"5", "true", "5.5"})
    @DisplayName("HU78 borde: un quiz_mode numerico o booleano rechaza con 422 y no crea nada")
    void aScalarQuizModeThatIsNotTextIsRejected(final String raw) throws Exception {
        final long valid = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"correct_index\":0}");

        assertRejectedAndNothingStored(composeRaw(raw, valid, "100.00", null), "quiz_mode: content.quiz_mode.invalid");
    }

    /**
     * Un objeto o una lista no se pueden leer como texto: es un error de tipo del cuerpo, 400,
     * igual que cualquier campo con el tipo equivocado.
     *
     * @param raw el valor JSON crudo de quiz_mode
     */
    @ParameterizedTest(name = "quiz_mode {0}")
    @ValueSource(strings = {"{}", "[\"WIZARD\"]"})
    @DisplayName("HU78 borde: un quiz_mode objeto o lista rechaza con 400 y no crea nada")
    void aStructuredQuizModeIsABadRequest(final String raw) throws Exception {
        final long valid = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"correct_index\":0}");

        composeRaw(raw, valid, "100.00", null).andExpect(status().isBadRequest());
        assertEquals(0, rows("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?"));
    }

    @Test
    @DisplayName("HU78 borde: quiz_mode null explicito es un cuestionario comun, igual que no enviarlo")
    void anExplicitNullQuizModeIsStandard() throws Exception {
        final long trueFalse = question(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}");

        composeRaw("null", trueFalse, "100.00", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quiz_mode").value("STANDARD"));
    }

    // ------------------------------------------------ que error gana cuando hay dos

    @Test
    @DisplayName("HU78 orden: con quiz_mode y grade_scale invalidos gana grade_scale (HU71), que se valida primero")
    void anInvalidGradeScaleIsReportedBeforeAnInvalidQuizMode() throws Exception {
        final long valid = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"correct_index\":0}");

        assertRejectedAndNothingStored(composeRaw("\"MAGO\"", valid, "100.00", 50),
                "grade_scale: content.grade_scale.invalid");
    }

    /**
     * Una pregunta ajena da 403 aunque ademas no sirva para el mago: se responde igual que hoy y la
     * respuesta no dice nada de la pregunta ajena (HU14, D8).
     */
    @Test
    @DisplayName("HU78 orden: en modo mago una pregunta ajena da 403 antes que las reglas del mago")
    void aForeignQuestionIsForbiddenBeforeTheWizardRules() throws Exception {
        final String owner = teacher;
        teacher = UUID.randomUUID().toString();
        final long foreign = question(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}");
        teacher = owner;

        compose("WIZARD", List.of(foreign))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertEquals(0, rows("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?"));
    }

    @Test
    @DisplayName("HU78 orden: en modo mago una pregunta dada de baja da 400 nombrandola, antes que las reglas")
    void aDeletedQuestionIsReportedBeforeTheWizardRules() throws Exception {
        final long deleted = question(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}");
        jdbc.update("UPDATE teoricos.items SET deleted_at = ? WHERE id = ?",
                Timestamp.from(Instant.now()), created.get(created.size() - 1));

        compose("WIZARD", List.of(deleted))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("la pregunta " + deleted + " esta dada de baja"));
        assertEquals(0, rows("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?"));
    }

    @Test
    @DisplayName("HU78 orden: en modo mago una pregunta que no sirve se informa antes que la suma de puntajes")
    void theWizardRulesAreReportedBeforeThePointsTotal() throws Exception {
        final long trueFalse = question(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}");

        assertRejectedAndNothingStored(composeRaw("\"WIZARD\"", trueFalse, "60.00", null),
                "items[0]: content.wizard.multiple_choice_only; item_version_id: " + trueFalse);
    }

    @Test
    @DisplayName("HU74 + HU78: un mago presentado como arcade se rechaza con 422 y no crea nada; clasico y solo avanzar se permiten")
    void aWizardPresentedAsArcadeIsRejected() throws Exception {
        final long valid = question(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, "{\"correct_index\":0}");

        assertRejectedAndNothingStored(composeWith("\"quiz_mode\": \"WIZARD\", \"presentation_mode\": \"ARCADE\"", valid),
                "presentation_mode: content.wizard.arcade_not_allowed");
        composeWith("\"quiz_mode\": \"WIZARD\", \"presentation_mode\": \"CLASSIC\", \"navigation\": \"FORWARD_ONLY\"",
                valid).andExpect(status().isCreated());
    }

    /**
     * Un pedido con una sola pregunta y el valor de quiz_mode tal cual viaja en el JSON, para probar
     * valores que no son texto.
     *
     * @param rawQuizMode el valor JSON crudo de quiz_mode
     * @param version     la pregunta
     * @param points      su puntaje
     * @param gradeScale  la escala, o {@code null} para no enviarla
     * @return la respuesta
     * @throws Exception si falla el pedido
     */
    private ResultActions composeRaw(final String rawQuizMode, final long version, final String points,
                                     final Integer gradeScale) throws Exception {
        final String scale = gradeScale == null ? "" : "\"grade_scale\": " + gradeScale + ", ";
        return mvc.perform(post(CONTENTS)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\": \"" + challenge + "\", " + scale + "\"quiz_mode\": " + rawQuizMode
                        + ", \"items\": [{\"item_version_id\": " + version + ", \"order\": 1, \"points\": "
                        + points + "}]}"));
    }

    private ResultActions composeWith(final String modeFields, final long version) throws Exception {
        return mvc.perform(post(CONTENTS)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\": \"" + challenge + "\", " + modeFields + ", \"items\": [{\"item_version_id\": "
                        + version + ", \"order\": 1, \"points\": 100.00}]}"));
    }

    private void assertRejectedAndNothingStored(final ResultActions response, final String message) throws Exception {
        response.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value(message));

        assertEquals(0, rows("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?"), "contenido");
        assertEquals(0, rows("SELECT count(*) FROM teoricos.challenge_owner WHERE challenge_id = ?"), "reclamo");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event WHERE kafka_key = ?",
                Integer.class, challenge.toString()), "aviso al motor");
        assertEquals(created.size(), jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.items WHERE author_id = ?", Integer.class, teacher), "copias");
    }

    private ResultActions compose(final String mode, final List<Long> versions) throws Exception {
        final StringBuilder questions = new StringBuilder();
        final String points = "%.2f".formatted(100.0 / versions.size()).replace(',', '.');
        for (int i = 0; i < versions.size(); i++) {
            // El ultimo absorbe el redondeo para que la suma de exactamente 100,00 (CI-69).
            final String share = i == versions.size() - 1 ? lastShare(versions.size(), points) : points;
            questions.append(i == 0 ? "" : ", ").append("""
                    {"item_version_id": %s, "order": %d, "points": %s}""".formatted(versions.get(i), i + 1, share));
        }
        final String quizMode = mode == null ? "" : "\"quiz_mode\": \"" + mode + "\", ";
        return mvc.perform(post(CONTENTS)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"challenge_id": "%s", %s"items": [%s]}
                        """.formatted(challenge, quizMode, questions)));
    }

    private static String lastShare(final int count, final String each) {
        return new BigDecimal("100.00")
                .subtract(new BigDecimal(each).multiply(BigDecimal.valueOf(count - 1L)))
                .toPlainString();
    }

    private long question(final ItemType type, final String payload, final String criterion) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Pregunta del mago " + created.size(), type, payload, criterion, now);
        final ItemEntity saved = items.save(item);
        created.add(saved.getId());
        return saved.getLatestVersion().getId();
    }

    private int rows(final String sql) {
        return jdbc.queryForObject(sql, Integer.class, challenge);
    }
}
