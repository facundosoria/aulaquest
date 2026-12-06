package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * D24 T-R4 - La biblioteca de criterios y de rubricas del curso, de punta a punta sobre H2 y con Cursos simulado:
 * cada criterio se guarda solo, una rubrica guarda sus criterios nuevos sueltos, editar crea una version, los dos
 * buscadores ignoran mayusculas y acentos, y solo un docente del curso la usa.
 */
@SpringBootTest
class SavedLibraryIntegrationTest {

    private static final String TEACHER = "11111111-1111-1111-1111-111111111111";
    private static final String READ_ONLY = "33333333-3333-3333-3333-333333333333";
    private static final String STRANGER = "44444444-4444-4444-4444-444444444444";
    private static final UUID COURSE = UUID.fromString("aaaaaaaa-0000-0000-0000-0000000000d4");
    private static final UUID OTHER_COURSE = UUID.fromString("aaaaaaaa-0000-0000-0000-0000000000d5");
    private static final String CRITERIA = "/api/theoretical-challenge/courses/" + COURSE + "/saved-criteria";
    private static final String RUBRICS = "/api/theoretical-challenge/courses/" + COURSE + "/saved-rubrics";
    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String OTHER_CRITERIA =
            "/api/theoretical-challenge/courses/" + OTHER_COURSE + "/saved-criteria";
    private static final String CONCEPT = "{\"key\":\"concepto\",\"name\":\"Concepto\","
            + "\"description\":\"Explica que es una pila\"}";
    private static final String TOTAL = "$.total_elements";
    private static final String FIELD = "$.errors[0].field";
    private static final String RULE = "$.errors[0].params.rule";
    /** Un emoji (U+1F600): 2 unidades UTF-16 y un solo code point. */
    private static final String EMOJI = Character.toString(0x1F600);

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private G02Port courses;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cleanUp();
        teaches(TEACHER, COURSE, CohortRole.PROFESSOR, true);
        teaches(TEACHER, OTHER_COURSE, CohortRole.PROFESSOR, true);
        teaches(READ_ONLY, COURSE, CohortRole.PROFESSOR_READ_ONLY, false);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
        jdbc.update("DELETE FROM teoricos.saved_rubric_criterion");
        jdbc.update("DELETE FROM teoricos.saved_rubric_version");
        jdbc.update("DELETE FROM teoricos.saved_rubric");
        jdbc.update("DELETE FROM teoricos.saved_criterion_version");
        jdbc.update("DELETE FROM teoricos.saved_criterion");
    }

    // ---------- Criterios sueltos ----------

    @Test
    @DisplayName("D24 T-R4 - un criterio se guarda solo, se ve, se edita con version nueva y se borra")
    void aCriterionIsSavedOnItsOwn() throws Exception {
        final String id = createCriterion(CONCEPT);

        mockMvc.perform(as(get(CRITERIA + "/" + id), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.key").value("concepto"))
                .andExpect(jsonPath("$.name").value("Concepto"));

        final String edited = "{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Explica LIFO\"}";
        mockMvc.perform(json(put(CRITERIA + "/" + id), TEACHER, edited))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.description").value("Explica LIFO"));
        // El mismo texto otra vez no crea una version.
        mockMvc.perform(json(put(CRITERIA + "/" + id), TEACHER, edited))
                .andExpect(jsonPath("$.version").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_criterion_version", Long.class))
                .isEqualTo(2L);

        mockMvc.perform(as(delete(CRITERIA + "/" + id), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(as(get(CRITERIA + "/" + id), TEACHER)).andExpect(status().isNotFound());
        mockMvc.perform(as(get(CRITERIA), TEACHER)).andExpect(jsonPath(TOTAL).value(0));
    }

    @Test
    @DisplayName("D24 T-R4 - el buscador de criterios busca en nombre y descripcion sin mayusculas ni acentos")
    void theCriteriaSearchFoldsCaseAndAccents() throws Exception {
        createCriterion("{\"key\":\"concepto\",\"name\":\"Definición\",\"description\":\"Que es una pila\"}");
        createCriterion("{\"key\":\"ejemplo\",\"name\":\"Ejemplo\",\"description\":\"Da un caso de USO real\"}");

        mockMvc.perform(as(get(CRITERIA).param("q", "DEFINICION"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath(TOTAL).value(1))
                .andExpect(jsonPath("$.content[0].name").value("Definición"));
        mockMvc.perform(as(get(CRITERIA).param("q", "uso"), TEACHER))
                .andExpect(jsonPath(TOTAL).value(1))
                .andExpect(jsonPath("$.content[0].key").value("ejemplo"));
        // Sin q, todos y por nombre.
        mockMvc.perform(as(get(CRITERIA), TEACHER))
                .andExpect(jsonPath(TOTAL).value(2))
                .andExpect(jsonPath("$.content[0].name").value("Definición"))
                .andExpect(jsonPath("$.content[1].name").value("Ejemplo"));
    }

    @Test
    @DisplayName("D24 T-R4 - un criterio suelto usa las mismas reglas y codigos que el de la pregunta")
    void aCriterionUsesTheItemRules() throws Exception {
        mockMvc.perform(json(post(CRITERIA), TEACHER,
                        "{\"key\":\"Con Espacios\",\"name\":\"Concepto\",\"description\":\"Algo\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("key"))
                .andExpect(jsonPath("$.errors[0].params.rule")
                        .value("item.criterion.open_answer.criteria_key_invalid"));
        mockMvc.perform(json(post(CRITERIA), TEACHER, "{\"key\":\"concepto\",\"name\":\" \",\"description\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("name"));
    }

    @Test
    @DisplayName("D24 T-R4 - un criterio suelto con 101 emojis de nombre o 1001 de descripcion es 400; los que entran se "
            + "prueban en SavedLibraryPostgresTest, porque H2 cuenta VARCHAR en UTF-16")
    void aCriterionRejectsLengthsOverTheLimitInCodePoints() throws Exception {
        mockMvc.perform(json(post(CRITERIA), TEACHER, criterionBody(EMOJI.repeat(101), "Algo")))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("name"))
                .andExpect(jsonPath(RULE).value("item.criterion.open_answer.criteria_name_too_long"));
        mockMvc.perform(json(post(CRITERIA), TEACHER, criterionBody("Concepto", EMOJI.repeat(1001))))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("description"))
                .andExpect(jsonPath(RULE).value("item.criterion.open_answer.criteria_description_too_long"));
    }

    // ---------- Rubricas ----------

    @Test
    @DisplayName("D24 T-R4 - una rubrica con 101 emojis de nombre es 400; los 100 que entran, en SavedLibraryPostgresTest")
    void aRubricRejectsANameOverTheLimitInCodePoints() throws Exception {
        mockMvc.perform(json(post(RUBRICS), TEACHER, rubricBody(EMOJI.repeat(101), null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("name"))
                .andExpect(jsonPath(RULE).value("library.rubric.name_too_long"));
    }

    @Test
    @DisplayName("D24 T-R4 - guardar una rubrica guarda tambien cada criterio nuevo suelto")
    void aRubricSavesEachNewCriterionOnItsOwn() throws Exception {
        final JsonNode rubric = createRubric(rubricBody("Rubrica de pilas", null, null));

        assertThat(rubric.get("version").asInt()).isEqualTo(1);
        assertThat(rubric.get("criteria")).hasSize(2);
        assertThat(rubric.get("criteria").get(0).get("weight").decimalValue()).isEqualByComparingTo("60");
        assertThat(rubric.get("criteria").get(1).get("key").stringValue()).isEqualTo("ejemplo");

        mockMvc.perform(as(get(CRITERIA), TEACHER))
                .andExpect(jsonPath(TOTAL).value(2));
        final String saved = rubric.get("criteria").get(0).get("saved_criterion_id").stringValue();
        mockMvc.perform(as(get(CRITERIA + "/" + saved), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Concepto"));
    }

    @Test
    @DisplayName("D24 T-R4 - una rubrica reusa un criterio guardado; si cambia su texto, crea su version siguiente")
    void aRubricReusesASavedCriterion() throws Exception {
        final String concept = createCriterion(CONCEPT);

        final JsonNode same = createRubric(rubricBody("Igual", concept, "Explica que es una pila"));
        assertThat(same.get("criteria").get(0).get("saved_criterion_id").stringValue()).isEqualTo(concept);
        assertThat(same.get("criteria").get(0).get("saved_criterion_version").asInt()).isEqualTo(1);

        final JsonNode changed = createRubric(rubricBody("Cambiada", concept, "Explica LIFO"));
        assertThat(changed.get("criteria").get(0).get("saved_criterion_version").asInt()).isEqualTo(2);
        // La primera rubrica sigue con la version que tenia.
        mockMvc.perform(as(get(RUBRICS + "/" + same.get("id").stringValue()), TEACHER))
                .andExpect(jsonPath("$.criteria[0].saved_criterion_version").value(1))
                .andExpect(jsonPath("$.criteria[0].description").value("Explica que es una pila"));
        // Un solo criterio "concepto" suelto, mas el "ejemplo" nuevo de cada rubrica.
        mockMvc.perform(as(get(CRITERIA).param("q", "concepto"), TEACHER)).andExpect(jsonPath(TOTAL).value(1));
    }

    @Test
    @DisplayName("D24 T-R4 - editar una rubrica crea su version siguiente y borrarla no borra sus criterios")
    void editingARubricCreatesAVersion() throws Exception {
        final String id = createRubric(rubricBody("Rubrica de pilas", null, null)).get("id").stringValue();

        mockMvc.perform(json(put(RUBRICS + "/" + id), TEACHER, rubricBody("Rubrica de colas", null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.name").value("Rubrica de colas"));

        mockMvc.perform(as(delete(RUBRICS + "/" + id), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(as(get(RUBRICS + "/" + id), TEACHER)).andExpect(status().isNotFound());
        mockMvc.perform(as(get(CRITERIA), TEACHER)).andExpect(jsonPath(TOTAL).value(4));
    }

    @Test
    @DisplayName("D24 T-R4 - el buscador de rubricas tambien busca por el nombre de sus criterios")
    void theRubricSearchLooksAtCriterionNames() throws Exception {
        createRubric(rubricBody("Rubrica de pilas", null, null));
        createRubric(rubricBody("Rubrica de colas", null, null)
                .replace("\"name\":\"Concepto\"", "\"name\":\"Precisión\""));

        mockMvc.perform(as(get(RUBRICS).param("q", "PRECISION"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath(TOTAL).value(1))
                .andExpect(jsonPath("$.content[0].name").value("Rubrica de colas"));
        mockMvc.perform(as(get(RUBRICS).param("q", "pilas"), TEACHER))
                .andExpect(jsonPath(TOTAL).value(1));
        mockMvc.perform(as(get(RUBRICS), TEACHER))
                .andExpect(jsonPath(TOTAL).value(2))
                .andExpect(jsonPath("$.content[0].name").value("Rubrica de colas"))
                .andExpect(jsonPath("$.content[0].criteria.length()").value(2));
    }

    @Test
    @DisplayName("D24 T-R4 - el buscador de rubricas ordena por nombre sin acentos y pagina en ese orden")
    void theRubricSearchSortsIgnoringAccents() throws Exception {
        for (final String name : new String[] {"zeta", "Árbol", "alfa"}) {
            createRubric(rubricBody(name, null, null));
        }

        mockMvc.perform(as(get(RUBRICS), TEACHER))
                .andExpect(jsonPath("$.content[*].name").value(contains("alfa", "Árbol", "zeta")));
        mockMvc.perform(as(get(RUBRICS).param("size", "1").param("page", "1"), TEACHER))
                .andExpect(jsonPath("$.content[0].name").value("Árbol"))
                .andExpect(jsonPath("$.total_pages").value(3));
    }

    @Test
    @DisplayName("D24 T-R4 - el buscador de rubricas tambien busca en su texto, sin mayusculas ni acentos")
    void theRubricSearchLooksInsideTheText() throws Exception {
        createRubric(textRubric("Pilas", "Pedí que explique \"LIFO\" con un ejemplo"));
        createRubric(textRubric("Colas", "Pedí que explique FIFO"));

        mockMvc.perform(as(get(RUBRICS).param("q", "PEDI QUE EXPLIQUE \"lifo"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath(TOTAL).value(1))
                .andExpect(jsonPath("$.content[0].name").value("Pilas"))
                .andExpect(jsonPath("$.content[0].general_instructions")
                        .value("Pedí que explique \"LIFO\" con un ejemplo"));
    }

    @Test
    @DisplayName("D24 T-R4 - una rubrica sin criterios ni texto, con pesos que no suman 100 o con 3 decimales es 400")
    void aRubricUsesTheItemRules() throws Exception {
        mockMvc.perform(json(post(RUBRICS), TEACHER, "{\"name\":\"Vacia\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("general_instructions"))
                .andExpect(jsonPath(RULE).value("library.rubric.content_required"));
        mockMvc.perform(json(post(RUBRICS), TEACHER, rubricBody("Mal", null, null).replace("40", "30")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].params.rule")
                        .value("item.criterion.open_answer.criteria_weights_sum"));
        mockMvc.perform(json(post(RUBRICS), TEACHER,
                        rubricBody("Mal", null, null).replace("60", "59.995").replace("40", "40.005")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].params.rule").value("item.criterion.open_answer.criteria_weight_scale"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_criterion", Long.class)).isZero();
    }

    // ---------- Rubricas de solo texto ----------

    @Test
    @DisplayName("D24 T-R4 - una rubrica de solo texto se guarda, se ve, se busca, se edita con version nueva y se borra")
    void aTextOnlyRubricHasTheWholeLifecycle() throws Exception {
        final JsonNode created = createRubric(textRubric("Mi rubrica de pilas", "Evalua si explica LIFO con un ejemplo"));
        final String id = created.get("id").stringValue();
        assertThat(created.get("version").asInt()).isEqualTo(1);
        assertThat(created.get("criteria")).isEmpty();
        assertThat(created.get("general_instructions").stringValue()).isEqualTo("Evalua si explica LIFO con un ejemplo");

        mockMvc.perform(as(get(RUBRICS + "/" + id), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.general_instructions").value("Evalua si explica LIFO con un ejemplo"))
                .andExpect(jsonPath("$.criteria.length()").value(0));
        mockMvc.perform(as(get(RUBRICS).param("q", "PILAS"), TEACHER))
                .andExpect(jsonPath(TOTAL).value(1))
                .andExpect(jsonPath("$.content[0].criteria.length()").value(0));

        mockMvc.perform(json(put(RUBRICS + "/" + id), TEACHER, textRubric("Mi rubrica de pilas", "Pide tambien FIFO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.general_instructions").value("Pide tambien FIFO"));

        mockMvc.perform(as(delete(RUBRICS + "/" + id), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(as(get(RUBRICS + "/" + id), TEACHER)).andExpect(status().isNotFound());
        mockMvc.perform(json(put(RUBRICS + "/" + id), TEACHER, textRubric("Otra", "Otro texto")))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(get(RUBRICS), TEACHER)).andExpect(jsonPath(TOTAL).value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_criterion", Long.class)).isZero();
    }

    @Test
    @DisplayName("D24 T-R4 - una rubrica de solo texto se carga en una pregunta tal como la devuelve la biblioteca, "
            + "con criteria vacia y saved_rubric_ref")
    void aTextOnlyRubricLoadsIntoAQuestionAsReturned() throws Exception {
        final String id = createRubric(textRubric("Pilas", "Evalua si explica LIFO")).get("id").stringValue();
        final JsonNode rubric = objectMapper.readTree(mockMvc.perform(as(get(RUBRICS + "/" + id), TEACHER))
                .andReturn().getResponse().getContentAsString());

        // Lo que hace el front: copia el texto, los criterios (aca []) y la referencia, sin tocar nada.
        final ObjectNode criterion = objectMapper.createObjectNode();
        criterion.set("grading_instructions", rubric.get("general_instructions"));
        criterion.set("criteria", rubric.get("criteria"));
        criterion.putObject("saved_rubric_ref").put("id", id).put("version", rubric.get("version").asInt());
        final ObjectNode item = objectMapper.createObjectNode().put("type", "OPEN_ANSWER")
                .put("statement", "Explica que es una pila");
        item.putObject("payload").put("instructions", "Con un ejemplo");
        item.set("criterion", criterion);

        mockMvc.perform(json(post(ITEMS).param("cohortId", COURSE.toString()), TEACHER,
                        objectMapper.writeValueAsString(item)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.criterion.grading_instructions").value("Evalua si explica LIFO"))
                .andExpect(jsonPath("$.criterion.criteria.length()").value(0))
                .andExpect(jsonPath("$.criterion.saved_rubric_ref.id").value(id));
    }

    @Test
    @DisplayName("D24 T-R4 - editar una rubrica puede sumarle criterios o sacarselos y dejar solo el texto")
    void editingMovesBetweenTextOnlyAndCriteria() throws Exception {
        final String id = createRubric(textRubric("Pilas", "Corregi con cuidado")).get("id").stringValue();

        mockMvc.perform(json(put(RUBRICS + "/" + id), TEACHER, rubricBody("Pilas", null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.criteria.length()").value(2));
        mockMvc.perform(json(put(RUBRICS + "/" + id), TEACHER,
                        "{\"name\":\"Pilas\",\"general_instructions\":\"Solo texto otra vez\",\"criteria\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3))
                .andExpect(jsonPath("$.criteria.length()").value(0));
    }

    @Test
    @DisplayName("D24 T-R4 - sin criterios, un texto en blanco es 400 content_required y uno de mas de 4000 es 400 "
            + "grading_instructions_too_long; los 4000 entran")
    void aTextOnlyRubricNeedsItsText() throws Exception {
        mockMvc.perform(json(post(RUBRICS), TEACHER, "{\"name\":\"Blanca\",\"general_instructions\":\"   \",\"criteria\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("general_instructions"))
                .andExpect(jsonPath(RULE).value("library.rubric.content_required"));
        mockMvc.perform(json(post(RUBRICS), TEACHER, textRubric("Larga", EMOJI.repeat(4001))))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("general_instructions"))
                .andExpect(jsonPath(RULE).value("item.criterion.open_answer.grading_instructions_too_long"));
        createRubric(textRubric("Justa", EMOJI.repeat(4000)));
    }

    @Test
    @DisplayName("D24 T-R4 - un docente de solo lectura no guarda una rubrica de solo texto (403) y quien no es docente "
            + "recibe 404")
    void aTextOnlyRubricKeepsTheAccessRules() throws Exception {
        final String body = textRubric("Ajena", "Texto");
        mockMvc.perform(json(post(RUBRICS), READ_ONLY, body)).andExpect(status().isForbidden());
        mockMvc.perform(json(post(RUBRICS), STRANGER, body)).andExpect(status().isNotFound());
        final String id = createRubric(body).get("id").stringValue();
        mockMvc.perform(json(put(RUBRICS + "/" + id), READ_ONLY, body)).andExpect(status().isForbidden());
        mockMvc.perform(as(delete(RUBRICS + "/" + id), READ_ONLY)).andExpect(status().isForbidden());
        mockMvc.perform(as(delete(RUBRICS + "/" + id), STRANGER)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("D24 T-R4 - criteria null explicito es una rubrica de solo texto, igual que sin la clave o con []")
    void anExplicitNullCriteriaIsATextOnlyRubric() throws Exception {
        final JsonNode created = createRubric(
                "{\"name\":\"Nula\",\"general_instructions\":\"Evalua la claridad\",\"criteria\":null}");

        assertThat(created.get("criteria")).isEmpty();
        assertThat(created.get("general_instructions").stringValue()).isEqualTo("Evalua la claridad");
        mockMvc.perform(json(post(RUBRICS), TEACHER, "{\"name\":\"Nula\",\"criteria\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("general_instructions"))
                .andExpect(jsonPath(RULE).value("library.rubric.content_required"));
    }

    @Test
    @DisplayName("D24 T-R4 - un criterio null dentro de criteria es 400 en su campo, no un 500, y no guarda nada")
    void aNullCriterionIsABadRequest() throws Exception {
        mockMvc.perform(json(post(RUBRICS), TEACHER,
                        "{\"name\":\"Con hueco\",\"general_instructions\":\"Texto\",\"criteria\":[null]}"))
                .andExpect(status().isBadRequest())
                // Un criterio null falla en sus cuatro campos; el orden de los errores no esta fijado.
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("criteria[0].key",
                        "criteria[0].name", "criteria[0].description", "criteria[0].weight")))
                .andExpect(jsonPath("$.errors[?(@.field == 'criteria[0].key')].params.rule")
                        .value(contains("item.criterion.open_answer.criteria_key_invalid")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_rubric", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_criterion", Long.class)).isZero();
    }

    @Test
    @DisplayName("D24 T-R4 - un saved_criterion_id de otro curso es 422 con su campo, no el 404 del curso, y no guarda "
            + "nada")
    void aCriterionOfAnotherCourseIsUnprocessable() throws Exception {
        final String foreign = createCriterion(OTHER_CRITERIA, CONCEPT);

        mockMvc.perform(json(post(RUBRICS), TEACHER, rubricBody("Ajena", foreign, "Explica que es una pila")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(fieldIs("criteria[0].saved_criterion_id"))
                .andExpect(jsonPath(RULE).value("library.criterion.not_found"));
        mockMvc.perform(as(get(CRITERIA + "/" + foreign), TEACHER)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_rubric", Long.class)).isZero();
    }

    @Test
    @DisplayName("D24 T-R4 - un saved_criterion_id sin saved_criterion_version es 400 con su campo")
    void aSavedCriterionNeedsTheVersionItStartedFrom() throws Exception {
        final String concept = createCriterion(CONCEPT);

        mockMvc.perform(json(post(RUBRICS), TEACHER, rubricBody("Sin version", concept, null, "Explica LIFO")))
                .andExpect(status().isBadRequest())
                .andExpect(fieldIs("criteria[0].saved_criterion_version"))
                .andExpect(jsonPath(RULE).value("library.criterion.version_required"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_rubric", Long.class)).isZero();
    }

    @Test
    @DisplayName("D24 T-R4 - cambiar el texto sobre una version vieja es 409 y no deshace la edicion de otro docente")
    void changingAnOldCopyIsAConflict() throws Exception {
        final String concept = createCriterion(CONCEPT);
        mockMvc.perform(json(put(CRITERIA + "/" + concept), TEACHER, criterionBody("Concepto", "Explica LIFO")))
                .andExpect(jsonPath("$.version").value(2));

        mockMvc.perform(json(post(RUBRICS), TEACHER, rubricBody("Vieja", concept, 1, "Explica FIFO")))
                .andExpect(status().isConflict())
                .andExpect(fieldIs("criteria[0].saved_criterion_version"))
                .andExpect(jsonPath(RULE).value("library.criterion.version_stale"))
                .andExpect(jsonPath("$.errors[0].params.currentVersion").value(2));

        mockMvc.perform(as(get(CRITERIA + "/" + concept), TEACHER))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.description").value("Explica LIFO"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_rubric", Long.class)).isZero();
    }

    @Test
    @DisplayName("D24 T-R4 - una copia vieja sin cambios usa su version y no toca la biblioteca")
    void anUnchangedOldCopyKeepsItsVersion() throws Exception {
        final String concept = createCriterion(CONCEPT);
        mockMvc.perform(json(put(CRITERIA + "/" + concept), TEACHER, criterionBody("Concepto", "Explica LIFO")));

        final JsonNode rubric = createRubric(rubricBody("Vieja", concept, 1, "Explica que es una pila"));
        assertThat(rubric.get("criteria").get(0).get("saved_criterion_version").asInt()).isEqualTo(1);
        assertThat(rubric.get("criteria").get(0).get("description").stringValue())
                .isEqualTo("Explica que es una pila");

        // Editar la rubrica sin tocar el criterio tampoco choca con la version 2.
        mockMvc.perform(json(put(RUBRICS + "/" + rubric.get("id").stringValue()), TEACHER,
                        rubricBody("Vieja renombrada", concept, 1, "Explica que es una pila")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criteria[0].saved_criterion_version").value(1));
        mockMvc.perform(as(get(CRITERIA + "/" + concept), TEACHER)).andExpect(jsonPath("$.version").value(2));
    }

    @Test
    @DisplayName("D24 T-R4 - una saved_criterion_version que no existe es 422 con su campo")
    void anUnknownVersionIsUnprocessable() throws Exception {
        final String concept = createCriterion(CONCEPT);

        mockMvc.perform(json(post(RUBRICS), TEACHER, rubricBody("Futura", concept, 5, "Explica LIFO")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(fieldIs("criteria[0].saved_criterion_version"))
                .andExpect(jsonPath(RULE).value("library.criterion.version_not_found"));
        mockMvc.perform(as(get(CRITERIA + "/" + concept), TEACHER)).andExpect(jsonPath("$.version").value(1));
    }


    @Test
    @DisplayName("DOC-06: offsets fuera de rango dan 400 en ambos buscadores")
    void oversizedOffsetsAreBadRequests() throws Exception {
        mockMvc.perform(as(get(CRITERIA).param("page", "2147483647").param("size", "50"), TEACHER))
                .andExpect(status().isBadRequest());
        mockMvc.perform(as(get(RUBRICS).param("page", "2147483647").param("size", "50"), TEACHER))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("DOC-07: una version inexistente o no positiva da 422 aun con texto identico")
    void anUnknownVersionWithIdenticalTextIsUnprocessable() throws Exception {
        final String concept = createCriterion(CONCEPT);
        for (final int version : new int[]{999, 0, -1}) {
            mockMvc.perform(json(post(RUBRICS), TEACHER,
                            rubricBody("Futura", concept, version, "Explica que es una pila")))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(fieldIs("criteria[0].saved_criterion_version"));
        }
    }


    @Test
    @DisplayName("DOC-03 / D24: conservar el criterio historico dado de baja permite renombrar su rubrica")
    void aDeletedCriterionMayOnlyBeRetainedByItsRubric() throws Exception {
        final String concept = createCriterion(CONCEPT);
        final JsonNode rubric = createRubric(rubricBody("Original", concept, 1, "Explica que es una pila"));
        mockMvc.perform(as(delete(CRITERIA + "/" + concept), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(json(put(RUBRICS + "/" + rubric.path("id").asString()), TEACHER,
                        rubricBody("Renombrada", concept, 1, "Explica que es una pila")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.criteria[0].saved_criterion_version").value(1));
        mockMvc.perform(json(post(RUBRICS), TEACHER,
                        rubricBody("Nueva", concept, 1, "Explica que es una pila")))
                .andExpect(status().isUnprocessableContent());
        mockMvc.perform(json(put(RUBRICS + "/" + rubric.path("id").asString()), TEACHER,
                        rubricBody("Cambiar criterio", concept, 1, "Texto cambiado")))
                .andExpect(status().isUnprocessableContent());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("DOC-02 / D24: una version esperada vieja da 409 tipado incluso con el texto vigente")
    void staleExpectedVersionsRejectUpdates(final boolean rubric) throws Exception {
        final String original = libraryBody(rubric, "Original");
        final String edited = libraryBody(rubric, "Editada");
        final String path = createLibraryResource(rubric, original);
        mockMvc.perform(json(put(path), TEACHER, edited)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));

        mockMvc.perform(json(put(path), TEACHER, expectingVersion(edited, 1)))
                .andExpect(status().isConflict())
                .andExpect(fieldIs("expected_version"))
                .andExpect(jsonPath(RULE).value("library.version_stale"))
                .andExpect(jsonPath("$.errors[0].params.currentVersion").value(2));
        mockMvc.perform(as(get(path), TEACHER)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.name").value("Editada"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("DOC-02 / D24: la version esperada vigente permite guardar")
    void matchingExpectedVersionsAllowUpdates(final boolean rubric) throws Exception {
        final String path = createLibraryResource(rubric, libraryBody(rubric, "Original"));
        mockMvc.perform(json(put(path), TEACHER, expectingVersion(libraryBody(rubric, "Editada"), 1)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("DOC-02 / D24: omitir expected_version conserva la edicion sin control de version del cliente")
    void missingExpectedVersionsKeepExistingBehavior(final boolean rubric) throws Exception {
        final String original = libraryBody(rubric, "Original");
        final String path = createLibraryResource(rubric, original);
        mockMvc.perform(json(put(path), TEACHER, libraryBody(rubric, "Editada"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        mockMvc.perform(json(put(path), TEACHER, original)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3)).andExpect(jsonPath("$.name").value("Original"));
    }

    @Test
    @DisplayName("H-39: dos criterios vivos con la misma clave en el curso son 409 con su campo y su regla")
    void aSecondCriterionWithTheSameKeyIsAConflict() throws Exception {
        final String first = createCriterion(CONCEPT);

        mockMvc.perform(json(post(CRITERIA), TEACHER, CONCEPT))
                .andExpect(status().isConflict())
                .andExpect(fieldIs("key"))
                .andExpect(jsonPath(RULE).value("library.criterion.key_taken"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.saved_criterion", Long.class)).isEqualTo(1L);

        // Una clave libre en el mismo curso se guarda, y la misma clave en otro curso tambien.
        mockMvc.perform(json(post(CRITERIA), TEACHER,
                        "{\"key\":\"ejemplo\",\"name\":\"Ejemplo\",\"description\":\"Da un caso\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(json(post(OTHER_CRITERIA), TEACHER, CONCEPT)).andExpect(status().isCreated());

        // Un criterio dado de baja deja libre su clave.
        mockMvc.perform(as(delete(CRITERIA + "/" + first), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(json(post(CRITERIA), TEACHER, CONCEPT)).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("H-39: editar un criterio con la clave de otro vivo del curso es 409; con su propia clave guarda")
    void editingIntoAnotherLiveKeyIsAConflict() throws Exception {
        final String first = CRITERIA + "/" + createCriterion(CONCEPT);
        final String second = CRITERIA + "/" + createCriterion(
                "{\"key\":\"ejemplo\",\"name\":\"Ejemplo\",\"description\":\"Da un caso\"}");

        mockMvc.perform(json(put(second), TEACHER, CONCEPT))
                .andExpect(status().isConflict())
                .andExpect(fieldIs("key"))
                .andExpect(jsonPath(RULE).value("library.criterion.key_taken"));
        mockMvc.perform(as(get(second), TEACHER)).andExpect(jsonPath("$.name").value("Ejemplo"))
                .andExpect(jsonPath("$.version").value(1));

        // Con su propia clave, y cambiando el nombre, la edicion guarda.
        mockMvc.perform(json(put(first), TEACHER, CONCEPT)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("H-40: el campo version del cuerpo se toma como version esperada: vieja da 409, la vigente guarda")
    void theVersionFieldIsCheckedLikeExpectedVersion() throws Exception {
        final String original = criterionBody("Original", "Explica que es una pila");
        final String path = CRITERIA + "/" + createCriterion(original);
        mockMvc.perform(json(put(path), TEACHER, criterionBody("Editada", "Explica LIFO")))
                .andExpect(jsonPath("$.version").value(2));

        mockMvc.perform(json(put(path), TEACHER, withField(original, "version", 1)))
                .andExpect(status().isConflict())
                .andExpect(fieldIs("expected_version"))
                .andExpect(jsonPath(RULE).value("library.version_stale"))
                .andExpect(jsonPath("$.errors[0].params.currentVersion").value(2));
        mockMvc.perform(as(get(path), TEACHER)).andExpect(jsonPath("$.name").value("Editada"));

        mockMvc.perform(json(put(path), TEACHER, withField(original, "version", 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3))
                .andExpect(jsonPath("$.name").value("Original"));
    }

    private static String withField(final String body, final String field, final int value) {
        return body.substring(0, body.length() - 1) + ",\"" + field + "\":" + value + "}";
    }

    private String createLibraryResource(final boolean rubric, final String body) throws Exception {
        return rubric ? RUBRICS + "/" + createRubric(body).path("id").asString()
                : CRITERIA + "/" + createCriterion(body);
    }

    private String libraryBody(final boolean rubric, final String name) {
        return rubric ? rubricBody(name, null, null) : criterionBody(name, "Explica que es una pila");
    }

    private static String expectingVersion(final String body, final int version) {
        return body.substring(0, body.length() - 1) + ",\"expected_version\":" + version + "}";
    }

    // ---------- Acceso (HU111) ----------

    @Test
    @DisplayName("D24 T-R4 - quien no es docente del curso recibe 404, aun para leer")
    void aStrangerGetsNotFound() throws Exception {
        final String id = createCriterion(CONCEPT);

        mockMvc.perform(as(get(CRITERIA), STRANGER)).andExpect(status().isNotFound());
        mockMvc.perform(as(get(CRITERIA + "/" + id), STRANGER)).andExpect(status().isNotFound());
        mockMvc.perform(as(get(RUBRICS), STRANGER)).andExpect(status().isNotFound());
        mockMvc.perform(json(post(CRITERIA), STRANGER, CONCEPT)).andExpect(status().isNotFound());
        mockMvc.perform(as(delete(CRITERIA + "/" + id), STRANGER)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("D24 T-R4 - un docente de solo lectura ve la biblioteca pero no escribe en ella (403)")
    void aReadOnlyTeacherReadsButDoesNotWrite() throws Exception {
        final String id = createCriterion(CONCEPT);

        mockMvc.perform(as(get(CRITERIA), READ_ONLY)).andExpect(status().isOk()).andExpect(jsonPath(TOTAL).value(1));
        mockMvc.perform(as(get(CRITERIA + "/" + id), READ_ONLY)).andExpect(status().isOk());
        mockMvc.perform(json(post(CRITERIA), READ_ONLY, CONCEPT)).andExpect(status().isForbidden());
        mockMvc.perform(json(put(CRITERIA + "/" + id), READ_ONLY, CONCEPT)).andExpect(status().isForbidden());
        mockMvc.perform(as(delete(CRITERIA + "/" + id), READ_ONLY)).andExpect(status().isForbidden());
        mockMvc.perform(json(post(RUBRICS), READ_ONLY, rubricBody("x", null, null))).andExpect(status().isForbidden());
    }

    // ---------- Ayudas ----------

    private static ResultMatcher fieldIs(final String field) {
        return jsonPath(FIELD).value(field);
    }

    private String rubricBody(final String name, final String savedConcept, final String conceptText) {
        return rubricBody(name, savedConcept, 1, conceptText);
    }

    /**
     * Una rubrica de dos criterios; el primero puede usar un criterio guardado. Se serializa con Jackson para que
     * un texto con comillas o barras no rompa el JSON.
     *
     * @param basedOn la saved_criterion_version del primero; {@code null} la omite
     */
    private String rubricBody(final String name, final String savedConcept, final Integer basedOn,
                              final String conceptText) {
        final ObjectNode body = objectMapper.createObjectNode();
        body.put("name", name);
        body.put("general_instructions", "Corregi con cuidado");
        final ArrayNode criteria = body.putArray("criteria");
        final ObjectNode concept = criteria.addObject();
        if (savedConcept != null) {
            concept.put("saved_criterion_id", savedConcept);
            if (basedOn != null) {
                concept.put("saved_criterion_version", basedOn);
            }
        }
        concept.put("key", "concepto");
        concept.put("name", "Concepto");
        concept.put("description", savedConcept == null ? "Explica que es una pila" : conceptText);
        concept.put("weight", 60);
        criteria.addObject().put("key", "ejemplo").put("name", "Ejemplo").put("description", "Da un caso")
                .put("weight", 40);
        return objectMapper.writeValueAsString(body);
    }

    private String textRubric(final String name, final String text) {
        return objectMapper.writeValueAsString(objectMapper.createObjectNode()
                .put("name", name).put("general_instructions", text));
    }

    private String criterionBody(final String name, final String description) {
        return objectMapper.writeValueAsString(objectMapper.createObjectNode()
                .put("key", "concepto").put("name", name).put("description", description));
    }

    private String createCriterion(final String body) throws Exception {
        return createCriterion(CRITERIA, body);
    }

    private String createCriterion(final String path, final String body) throws Exception {
        final String response = mockMvc.perform(json(post(path), TEACHER, body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").stringValue();
    }

    private JsonNode createRubric(final String body) throws Exception {
        final String response = mockMvc.perform(json(post(RUBRICS), TEACHER, body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response);
    }

    private void teaches(final String user, final UUID cohort, final CohortRole role, final boolean canWrite) {
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(cohort), eq(UUID.fromString(user))))
                .thenReturn(Optional.of(new CohortMembership(cohort, role, true, canWrite)));
    }

    private static MockHttpServletRequestBuilder json(final MockHttpServletRequestBuilder builder,
                                                      final String user, final String body) {
        return as(builder, user).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder builder, final String user) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
