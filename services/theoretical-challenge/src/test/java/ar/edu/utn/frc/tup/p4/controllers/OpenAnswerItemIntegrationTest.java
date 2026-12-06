package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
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
import tools.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * HU13 - CA1 y CA3 contra la base de verdad (H2): la respuesta abierta se da de alta
 * y se edita con o sin rubrica, exige enunciado y consigna, y lo que se guarda sin
 * rubrica es un objeto vacio.
 */
@SpringBootTest
class OpenAnswerItemIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER = "ef339451-7a9d-555c-9ca8-0e7ca07e000b";
    private static final String STATEMENT = "Explica que es la inversion de dependencias";
    private static final String INSTRUCTIONS = "Responde en no mas de diez lineas, con un ejemplo";
    private static final String RUBRIC = "Menciona abstracciones y da un ejemplo propio";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ItemVersionRepository itemVersionRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        // HU20: los repositorios ya no borran; se limpia con SQL, como el resto de los tests.
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    @DisplayName("CA1/CA3 - Alta con rubrica: se guardan enunciado, consigna y rubrica")
    void creatingWithARubricStoresIt() throws Exception {
        final String body = """
                {"type": "OPEN_ANSWER", "statement": "%s",
                 "payload": {"instructions": "%s"}, "criterion": {"rubric": "%s"}}
                """.formatted(STATEMENT, INSTRUCTIONS, RUBRIC);

        final JsonNode created = create(body);

        assertThat(created.at("/criterion/rubric").asText()).isEqualTo(RUBRIC);
        final ItemVersionEntity stored = itemVersionRepository.findById(created.get("item_version_id").asLong())
                .orElseThrow();
        assertThat(stored.getType()).isEqualTo(ItemType.OPEN_ANSWER);
        assertThat(stored.getStatement()).isEqualTo(STATEMENT);
        assertThat(objectMapper.readTree(stored.getPayload()).path("instructions").asText()).isEqualTo(INSTRUCTIONS);
        assertThat(objectMapper.readTree(stored.getCriterion()).path("rubric").asText()).isEqualTo(RUBRIC);
    }

    @Test
    @DisplayName("CA3 - Alta sin criterion: se guarda igual, con una rubrica vacia")
    void creatingWithoutCriterionStoresAnEmptyRubric() throws Exception {
        final String body = """
                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"}}
                """.formatted(STATEMENT, INSTRUCTIONS);

        final JsonNode created = create(body);

        final ItemVersionEntity stored = itemVersionRepository.findById(created.get("item_version_id").asLong())
                .orElseThrow();
        assertThat(stored.getCriterion()).isEqualTo("{}");
    }

    @Test
    @DisplayName("CA3 - Un criterion null explicito cuenta como no mandarlo")
    void anExplicitNullCriterionIsTheSameAsNone() throws Exception {
        final String body = """
                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"}, "criterion": null}
                """.formatted(STATEMENT, INSTRUCTIONS);

        final JsonNode created = create(body);

        assertThat(itemVersionRepository.findById(created.get("item_version_id").asLong()).orElseThrow().getCriterion())
                .isEqualTo("{}");
    }

    @Test
    @DisplayName("Edicion: sacarle la rubrica a una abierta crea una version nueva sin tocar la anterior")
    void editingRemovesTheRubricInANewVersion() throws Exception {
        final JsonNode created = create("""
                {"type": "OPEN_ANSWER", "statement": "%s",
                 "payload": {"instructions": "%s"}, "criterion": {"rubric": "%s"}}
                """.formatted(STATEMENT, INSTRUCTIONS, RUBRIC));
        final long itemId = created.get("item_id").asLong();
        final long firstVersion = created.get("item_version_id").asLong();

        mockMvc.perform(asTeacher(put(BASE_URL + "/" + itemId)).contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed("""
                                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "Otra consigna"}}
                                """.formatted(STATEMENT))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_number").value(2))
                .andExpect(jsonPath("$.payload.instructions").value("Otra consigna"));

        assertThat(itemVersionRepository.count()).isEqualTo(2);
        assertThat(itemVersionRepository.findById(firstVersion).orElseThrow().getCriterion()).contains(RUBRIC);
    }

    @Test
    @DisplayName("Edicion: agregarle la rubrica a una abierta que no tenia")
    void editingAddsARubric() throws Exception {
        final long itemId = create("""
                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"}}
                """.formatted(STATEMENT, INSTRUCTIONS)).get("item_id").asLong();

        mockMvc.perform(asTeacher(put(BASE_URL + "/" + itemId)).contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed("""
                                {"type": "OPEN_ANSWER", "statement": "%s",
                                 "payload": {"instructions": "%s"}, "criterion": {"rubric": "%s"}}
                                """.formatted(STATEMENT, INSTRUCTIONS, RUBRIC))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_number").value(2))
                .andExpect(jsonPath("$.criterion.rubric").value(RUBRIC));
    }

    @Test
    @DisplayName("Consigna opcional - Con la consigna en blanco la pregunta se crea igual")
    void withoutInstructionsIsAccepted() throws Exception {
        final JsonNode created = create("""
                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "  "}}
                """.formatted(STATEMENT));

        assertThat(created.get("item_version_id").asLong()).isPositive();
        assertThat(itemRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Consigna opcional - Una consigna que no es texto se rechaza con 400 en el campo exacto, y no se persiste nada")
    void anInstructionsThatIsNotTextIsRejected() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": 3}}
                        """.formatted(STATEMENT)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value(containsString("payload.instructions: item.payload.open_answer.instructions_must_be_text")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("CA1 - Sin enunciado se rechaza aunque tenga consigna")
    void withoutStatementIsRejected() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "OPEN_ANSWER", "statement": "", "payload": {"instructions": "%s"}}
                        """.formatted(INSTRUCTIONS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("statement:")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("CA3 - Una rubrica que no es texto se rechaza")
    void aRubricThatIsNotTextIsRejected() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "OPEN_ANSWER", "statement": "%s",
                         "payload": {"instructions": "%s"}, "criterion": {"rubric": 10}}
                        """.formatted(STATEMENT, INSTRUCTIONS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value(containsString("criterion.rubric: item.criterion.open_answer.rubric_must_be_text")));
    }

    @Test
    @DisplayName("D24 T-R1 - Alta con criterios, pesos con decimales y saved_rubric_ref: se guardan y se releen igual")
    void creatingWithCriteriaStoresThem() throws Exception {
        final JsonNode created = create("""
                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                 "criterion": {"grading_instructions": "No penalizar la ortografia",
                   "criteria": [%s],
                   "saved_rubric_ref": {"id": "3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b", "version": 3}}}
                """.formatted(STATEMENT, INSTRUCTIONS, criteria("33.3", "66.7")));

        assertThat(created.at("/criterion/criteria/0/weight").decimalValue()).isEqualByComparingTo("33.3");
        assertThat(created.at("/criterion/criteria/1/key").asText()).isEqualTo("ejemplo");
        assertThat(created.at("/criterion/saved_rubric_ref/version").asInt()).isEqualTo(3);
        final JsonNode stored = objectMapper.readTree(itemVersionRepository
                .findById(created.get("item_version_id").asLong()).orElseThrow().getCriterion());
        assertThat(stored.at("/criteria/1/weight").decimalValue()).isEqualByComparingTo("66.7");
        assertThat(stored.at("/criteria/0/description").asText()).isEqualTo("Explica que es y para que sirve");
    }

    @Test
    @DisplayName("D24 T-R1 - Cambiar un peso crea una version nueva y la anterior conserva sus criterios")
    void editingAWeightCreatesANewVersion() throws Exception {
        final JsonNode created = create("""
                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                 "criterion": {"criteria": [%s]}}
                """.formatted(STATEMENT, INSTRUCTIONS, criteria("60", "40")));
        final long itemId = created.get("item_id").asLong();
        final long firstVersion = created.get("item_version_id").asLong();

        mockMvc.perform(asTeacher(put(BASE_URL + "/" + itemId)).contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed("""
                                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                                 "criterion": {"criteria": [%s]}}
                                """.formatted(STATEMENT, INSTRUCTIONS, criteria("50", "50")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_number").value(2))
                .andExpect(jsonPath("$.criterion.criteria[0].weight").value(50));

        final JsonNode first = objectMapper.readTree(itemVersionRepository.findById(firstVersion).orElseThrow()
                .getCriterion());
        assertThat(first.at("/criteria/0/weight").asInt()).isEqualTo(60);
    }

    @Test
    @DisplayName("D24 T-R1 - Pesos que suman 99.90 se rechazan con 400 en criterion.criteria, y no se persiste nada")
    void weightsThatDoNotAddUpTo100AreRejected() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                         "criterion": {"criteria": [%s]}}
                        """.formatted(STATEMENT, INSTRUCTIONS, criteria("60", "39.90"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value(containsString("criterion.criteria: item.criterion.open_answer.criteria_weights_sum")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("D24 T-R1 - Pesos que suman 99.99 (3 x 33,33 en tercios) se aceptan dentro de la tolerancia 0,05")
    void weightsThatAddUpTo9999AreAccepted() throws Exception {
        create("""
                {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                 "criterion": {"criteria": [%s]}}
                """.formatted(STATEMENT, INSTRUCTIONS, criteria("33.33", "66.66")));
    }

    @Test
    @DisplayName("D24 CI-69 - Un peso con 3 decimales se rechaza con 400 en la ruta del criterio, y no se persiste nada")
    void aWeightWithThreeDecimalsIsRejectedCi69() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                         "criterion": {"criteria": [%s]}}
                        """.formatted(STATEMENT, INSTRUCTIONS, criteria("59.995", "40.005"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        containsString("criterion.criteria[0].weight: item.criterion.open_answer.criteria_weight_scale")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("D24 - Un rubric_ref sin grading_instructions se rechaza con 400, como lo rechazaria el Tema 07")
    void aRubricRefWithoutGradingInstructionsIsRejected() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                         "criterion": {"rubric_ref": {"id": "r-1", "version": 2}}}
                        """.formatted(STATEMENT, INSTRUCTIONS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString(
                        "criterion.rubric_ref: item.criterion.open_answer.rubric_ref_requires_grading_instructions")));

        assertThat(itemRepository.count()).isZero();
    }

    @Test
    @DisplayName("D24 T-R1 - Un peso invalido se rechaza con 400 en la ruta del criterio")
    void anInvalidWeightIsRejectedWithItsPath() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "OPEN_ANSWER", "statement": "%s", "payload": {"instructions": "%s"},
                         "criterion": {"criteria": [%s]}}
                        """.formatted(STATEMENT, INSTRUCTIONS, criteria("100", "0"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        containsString("criterion.criteria[1].weight: item.criterion.open_answer.criteria_weight_invalid")));
    }

    private static String criteria(final String conceptWeight, final String exampleWeight) {
        return """
                {"key": "concepto", "name": "Concepto", "description": "Explica que es y para que sirve", "weight": %s},
                {"key": "ejemplo", "name": "Ejemplo", "description": "Da un ejemplo propio correcto", "weight": %s}
                """.formatted(conceptWeight, exampleWeight);
    }

    @Test
    @DisplayName("El criterion sigue siendo obligatorio para los tipos autocorregibles")
    void theCriterionIsStillRequiredForAutoGradedTypes() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"type": "MULTIPLE_CHOICE", "statement": "%s", "payload": {"options": ["a", "b"]}}
                        """.formatted(STATEMENT)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("criterion: item.criterion.required"));

        assertThat(itemRepository.count()).isZero();
    }

    private JsonNode create(final String body) throws Exception {
        final String response = mockMvc.perform(asTeacher(post(BASE_URL))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("OPEN_ANSWER"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response);
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder builder) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
