package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.stream.Stream;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * HU38, tareas de testing del alta en el banco, por HTTP y contra la base:
 *
 * <ul>
 *   <li>#3075: alta valida de las tres variantes, y la pregunta guardada da un
 *       resultado valido para cualquier valor sorteado (CA1, escenario 1).</li>
 *   <li>#3076: rechazo con 400 en el campo exacto de una variable no declarada o de
 *       un rango con {@code min >= max}, sin persistir nada (CA2, escenario 2).</li>
 *   <li>#3079: una formula que intenta algo que no es una operacion matematica se
 *       rechaza y no se ejecuta.</li>
 * </ul>
 */
@SpringBootTest
class CalculatedItemBankIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String ITEMS = "/api/theoretical-challenge/items";

    /** Escenario 1 de la HU: x en [1,10] y la formula x * 2. */
    private static final String X_TIMES_TWO = """
            {"type": "CALCULATED", "statement": "Calcule el doble de {x}",
             "payload": {"variables": [{"name": "x", "min": 1, "max": 10, "type": "INTEGER"}]},
             "criterion": {"formula": "x * 2", "tolerance": 0}}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ItemRepository items;

    @Autowired
    private ItemVersionRepository versions;

    @Autowired
    private FormulaEvaluator evaluator;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String teacher;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este profesor. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE author_id = ?)", teacher);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE author_id = ?)", teacher);
        jdbc.update("DELETE FROM teoricos.items WHERE author_id = ?", teacher);
    }

    // ---------------------------------------------------------------- #3075

    @Test
    @DisplayName("#3075 - Escenario 1: x en [1,10] con x * 2 se crea con la formula en el criterion y las variables en el payload")
    void aValidCalculatedIsCreatedAndPersisted() throws Exception {
        final JsonNode created = created(create(X_TIMES_TWO).andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CALCULATED"))
                .andExpect(jsonPath("$.version_number").value(1)));

        final ItemVersionEntity version = versions.findById(created.path("item_version_id").asLong()).orElseThrow();
        assertThat(version.getType()).isEqualTo(ItemType.CALCULATED);
        assertThat(mapper.readTree(version.getPayload()).at("/variables/0/name").asText()).isEqualTo("x");
        assertThat(mapper.readTree(version.getCriterion()).path("formula").asText()).isEqualTo("x * 2");
        assertThat(items.findById(created.path("item_id").asLong()).orElseThrow().getAuthorId()).isEqualTo(teacher);
    }

    @Test
    @DisplayName("#3075 - Escenario 1 / CA1: la pregunta guardada da 2x para cada valor posible de x, y cada sorteo cae en [1,10]")
    void theSavedQuestionGivesAValidResultForAnyDrawnValue() throws Exception {
        final ItemVersionEntity version = versions.findById(
                created(create(X_TIMES_TWO).andExpect(status().isCreated())).path("item_version_id").asLong()).orElseThrow();
        final CalculatedDefinition definition = CalculatedDefinition.of(mapper.readTree(version.getPayload()),
                mapper.readTree(version.getCriterion()));

        for (int x = 1; x <= 10; x++) {
            assertThat(evaluator.result(definition.formula(), Map.of("x", BigDecimal.valueOf(x))))
                    .isEqualByComparingTo(BigDecimal.valueOf(2L * x));
        }
        final SplittableRandom random = new SplittableRandom();
        for (int i = 0; i < 200; i++) {
            final BigDecimal x = definition.draw(random).get("x");
            assertThat(x).isBetween(BigDecimal.ONE, BigDecimal.TEN);
            assertThat(evaluator.result(definition.formula(), Map.of("x", x))).isEqualByComparingTo(x.multiply(BigDecimal.TWO));
        }
    }

    @Test
    @DisplayName("#3075 - Las otras dos variantes validas tambien se crean: opcion multiple y simple sin tipo")
    void theOtherVariantsAreCreated() throws Exception {
        create("""
                {"type": "CALCULATED_MULTIPLE_CHOICE", "statement": "Area de base {b} y altura {h}",
                 "payload": {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                                           {"name": "h", "min": 0.5, "max": 5.5, "type": "DECIMAL"}]},
                 "criterion": {"formula": "b * h", "distractor_count": 3}}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.type").value("CALCULATED_MULTIPLE_CHOICE"));
        create("""
                {"type": "CALCULATED_SIMPLE", "statement": "El triple de {x} mas dos",
                 "payload": {"variables": [{"name": "x", "min": 1, "max": 10}]},
                 "criterion": {"formula": "3 * x + 2", "tolerance": 0.01}}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.type").value("CALCULATED_SIMPLE"));
    }

    @Test
    @DisplayName("#3075 - El front manda snake_case: distractor_count se acepta y se guarda como distractor_count")
    void snakeCaseFromTheFrontIsAccepted() throws Exception {
        final JsonNode created = created(create("""
                {"type": "CALCULATED_MULTIPLE_CHOICE", "statement": "El doble de {x}",
                 "payload": {"variables": [{"name": "x", "min": 1, "max": 50, "type": "INTEGER"}]},
                 "criterion": {"formula": "x * 2", "distractor_count": 2}}
                """).andExpect(status().isCreated()));

        final ItemVersionEntity version = versions.findById(created.path("item_version_id").asLong()).orElseThrow();
        assertThat(mapper.readTree(version.getCriterion()).path("distractor_count").asInt()).isEqualTo(2);
    }

    // ---------------------------------------------------------------- #3076

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"CALCULATED", "CALCULATED_MULTIPLE_CHOICE", "CALCULATED_SIMPLE"})
    @DisplayName("#3076 - Escenario 2 / CA2: una variable no declarada es 400 en criterion.formula, en las tres variantes")
    void anUndeclaredVariableIsRejectedOnTheFormula(final ItemType type) throws Exception {
        assertRejectedWithoutPersisting(body(type, "{\"name\": \"x\", \"min\": 1, \"max\": 10, \"type\": \"INTEGER\"}",
                        "x * y"),
                "criterion.formula: item.criterion.calculated.undeclared_variable_in_formula");
    }

    static Stream<Arguments> invalidRanges() {
        return Stream.of(Arguments.of(10, 1), Arguments.of(5, 5), Arguments.of(0, -3));
    }

    @ParameterizedTest(name = "min={0}, max={1}")
    @MethodSource("invalidRanges")
    @DisplayName("#3076 - Un rango con min >= max es 400 en la variable exacta")
    void anInvalidRangeIsRejectedOnTheVariable(final int min, final int max) throws Exception {
        assertRejectedWithoutPersisting(body(ItemType.CALCULATED, """
                        {"name": "a", "min": 1, "max": 10, "type": "INTEGER"},
                        {"name": "b", "min": %d, "max": %d, "type": "INTEGER"}""".formatted(min, max), "a + b"),
                "payload.variables[1]: item.payload.calculated.variable_range_invalid");
    }

    @Test
    @DisplayName("#3076 - Los dos errores juntos se informan juntos, cada uno en su campo")
    void bothErrorsAreReportedTogether() throws Exception {
        create(body(ItemType.CALCULATED, "{\"name\": \"x\", \"min\": 7, \"max\": 7, \"type\": \"INTEGER\"}", "x * y"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString(
                        "payload.variables[0]: item.payload.calculated.variable_range_invalid")));
    }

    // ---------------------------------------------------------------- #3079

    /**
     * Formulas que, si se ejecutaran, harian algo fuera de la aritmetica: cortar la JVM,
     * lanzar un proceso, crear un archivo, dormir el hilo o evaluar una expresion de otro
     * lenguaje (SpEL, EL, JavaScript).
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "System.exit(1)",
            "java.lang.Runtime.getRuntime().exec(\\\"calc\\\")",
            "java.nio.file.Files.createFile(java.nio.file.Path.of(\\\"hu38-3079.txt\\\"))",
            "Thread.sleep(10000)",
            "T(java.lang.System).exit(1)",
            "#{T(java.lang.Runtime).getRuntime()}",
            "${x}",
            "eval(\\\"x\\\")",
            "x; x",
            "x > 2",
            "x == 2",
            "x = 2",
            "new Object()",
            "import java.io.File"})
    @DisplayName("#3079 - Seguridad: una formula que no es aritmetica es 400 en criterion.formula y no se ejecuta")
    void aFormulaOutsideMathIsRejectedAndNotExecuted(final String formula) throws Exception {
        final long startedAt = System.nanoTime();

        assertRejectedWithoutPersisting(body(ItemType.CALCULATED,
                        "{\"name\": \"x\", \"min\": 1, \"max\": 10, \"type\": \"INTEGER\"}", formula),
                "criterion.formula: item.criterion.calculated.formula_invalid");

        // Si se hubiera ejecutado: la JVM no seguiria, el archivo existiria o el pedido
        // habria tardado lo que dice el sleep.
        assertThat(Path.of("hu38-3079.txt")).doesNotExist();
        assertThat(System.nanoTime() - startedAt).isLessThan(5_000_000_000L);
    }

    private void assertRejectedWithoutPersisting(final String body, final String fieldAndKey) throws Exception {
        final long itemsBefore = items.count();
        final long versionsBefore = versions.count();

        create(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString(fieldAndKey)));

        assertThat(items.count()).as("no se persiste el item").isEqualTo(itemsBefore);
        assertThat(versions.count()).as("no se persiste la version").isEqualTo(versionsBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items WHERE author_id = ?", Long.class, teacher))
                .isZero();
    }

    private static String body(final ItemType type, final String variables, final String formula) {
        final String criterion = type == ItemType.CALCULATED_MULTIPLE_CHOICE
                ? "{\"formula\": \"" + formula + "\"}"
                : "{\"formula\": \"" + formula + "\", \"tolerance\": 0}";
        return """
                {"type": "%s", "statement": "Pregunta calculada",
                 "payload": {"variables": [%s]},
                 "criterion": %s}
                """.formatted(type, variables, criterion);
    }

    private ResultActions create(final String body) throws Exception {
        return mvc.perform(asTeacher(post(ITEMS)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode created(final ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
