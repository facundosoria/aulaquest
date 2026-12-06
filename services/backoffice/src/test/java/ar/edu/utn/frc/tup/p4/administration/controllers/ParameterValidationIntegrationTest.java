package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.empty;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Joaquin's S3-02 (ParameterValidationService with the Strategy per value type,
 * replacing the switch of ParameterValueRules) through the two HTTP doors that use it:
 * PUT /parameters/{key} (global update, throws) and POST /parameters/{key}/validate (course
 * override, answers 200 with valid=false). The unit tests of every strategy and the parity test
 * check the rules in isolation; this class checks what they cannot see on a real PostgreSQL
 * migrated by Flyway and the real Spring Security chain: the HTTP status and the errors[] contract
 * of a refusal, that a refused value leaves no trace (value, version, history and outbox), and
 * that the SYSTEM parameters stay out of the course validation.
 * The creation drawer, the seed against the strategies and the range refusal of an INTEGER are
 * covered by ParameterDefinitionCatalogIntegrationTest and are not repeated here.
 * Seeded parameters are only read or refused, never changed: every test that needs a successful
 * change creates its own definition (keys that start with "it.") and removes it afterwards.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestConstructor(autowireMode = AutowireMode.ALL)
@DisplayName("S3-02 ParameterValidationService through PUT and validate on PostgreSQL (cross-testing Joaquin)")
class ParameterValidationIntegrationTest {

    /** Real PostgreSQL, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static final String BASE_URL = "/api/backoffice/parameters";
    private static final String ADMIN_ID = "0a7c4e52-91d3-5b68-a4f1-3c8e2d6b9f10";
    private static final String CREATED_KEY_PREFIX = "it.";
    private static final String REASON = "{\"reason\": \"Cross-testing S3-02\"}";

    private static final String VERSION_SQL =
            "SELECT version FROM administration.global_parameter WHERE param_key = ?";
    private static final String STORED_VALUE_SQL =
            "SELECT value::text FROM administration.global_parameter WHERE param_key = ?";
    private static final String OVERRIDE_VALUE_SQL =
            "SELECT value::text FROM administration.organization_parameter WHERE param_key = ? AND organization_id = ?";
    private static final String COUNT_OVERRIDE_HISTORY_SQL =
            "SELECT count(*) FROM administration.organization_parameter_history WHERE param_key = ?";
    private static final String COUNT_HISTORY_SQL =
            "SELECT count(*) FROM administration.global_parameter_history WHERE param_key = ?";
    private static final String COUNT_OUTBOX_SQL =
            "SELECT count(*) FROM administration.outbox_message WHERE aggregate_id = ?";

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    private MockMvc mockMvc;

    ParameterValidationIntegrationTest(WebApplicationContext webApplicationContext,
                                       JdbcTemplate jdbcTemplate,
                                       ObjectMapper objectMapper) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * Points the context at the PostgreSQL container, with the production schema applied by Flyway.
     *
     * @param registry dynamic test properties
     */
    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    /** Removes what the test created, so the next one starts from the Flyway seed alone. */
    @AfterEach
    void removeCreatedRows() {
        String pattern = CREATED_KEY_PREFIX + "%";
        jdbcTemplate.update("DELETE FROM administration.outbox_message WHERE aggregate_id LIKE ?", pattern);
        jdbcTemplate.update("DELETE FROM administration.organization_parameter_history WHERE param_key LIKE ?",
                pattern);
        jdbcTemplate.update("DELETE FROM administration.organization_parameter WHERE param_key LIKE ?", pattern);
        jdbcTemplate.update("DELETE FROM administration.global_parameter_history WHERE param_key LIKE ?", pattern);
        jdbcTemplate.update("DELETE FROM administration.global_parameter WHERE param_key LIKE ?", pattern);
        jdbcTemplate.update("DELETE FROM administration.organization_parameter_definition"
                + " WHERE param_key LIKE ?", pattern);
        jdbcTemplate.update("DELETE FROM administration.parameter_definition WHERE param_key LIKE ?", pattern);

        // Keep PAR-12 isolated across tests: clean any organization override or outbox created for PAR-12
        cleanPar12OrganizationState();
    }

    private void cleanPar12OrganizationState() {
        jdbcTemplate.update("DELETE FROM administration.outbox_message WHERE aggregate_id = 'PAR-12'");
        jdbcTemplate.update("DELETE FROM administration.organization_parameter_history WHERE param_key = 'PAR-12'"
                + " AND organization_id = ?", TestOrganizations.ORGANIZATION_ID);
        jdbcTemplate.update("DELETE FROM administration.organization_parameter WHERE param_key = 'PAR-12'"
                + " AND organization_id = ?", TestOrganizations.ORGANIZATION_ID);
    }

    // ------------------------------------------------------------------
    // PUT /parameters/{key}: a valid value goes through the strategy
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PUT with a valid value moves the version, writes the history and leaves a message in the outbox")
    void update_validValue_persistsAndEmitsInTheSameTransaction() throws Exception {
        // GIVEN an INTEGER definition between 1 and 10 whose default is 5
        String key = createDefinition("INTEGER", number(5), rules("{\"min\":1,\"max\":10}"));
        int outboxBefore = count(COUNT_OUTBOX_SQL, key);

        // WHEN an ADMIN sends a value inside the range
        ResultActions result = mockMvc.perform(updateOf(key, "8"));

        // THEN it answers 200 with version 2
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        // THEN the organization override, its history and the outbox moved together; the shared default did not
        assertSameJson(number(8), objectMapper.readTree(jdbcTemplate.queryForObject(OVERRIDE_VALUE_SQL, String.class, key, TestOrganizations.ORGANIZATION_ID)));
        assertSameJson(number(5), storedJson(key));
        assertThat(count(COUNT_OVERRIDE_HISTORY_SQL, key)).isEqualTo(1);
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);
        assertThat(count(COUNT_OUTBOX_SQL, key)).isGreaterThan(outboxBefore);
    }

    @Test
    @DisplayName("PUT of a whole decimal on an INTEGER parameter stores it as an integer")
    void update_wholeDecimalOnInteger_isStoredAsInteger() throws Exception {
        // GIVEN an INTEGER definition between 1 and 10 whose default is 5
        String key = createDefinition("INTEGER", number(5), rules("{\"min\":1,\"max\":10}"));

        // WHEN the client sends 7.0, as a front-end number input may do
        ResultActions result = mockMvc.perform(updateOf(key, "7.0"));

        // THEN it is accepted and stored as the integer 7, not as 7.0
        result.andExpect(status().isOk());
        String stored = jdbcTemplate.queryForObject(OVERRIDE_VALUE_SQL, String.class, key, TestOrganizations.ORGANIZATION_ID);
        assertSameJson(number(7), objectMapper.readTree(stored));
        assertSameJson(number(5), storedJson(key));
    }

    @Test
    @DisplayName("PUT of a decimal with a fraction on an INTEGER parameter answers 400 and changes nothing")
    void update_fractionOnInteger_answers400() throws Exception {
        // GIVEN an INTEGER definition between 1 and 10 whose default is 5
        String key = createDefinition("INTEGER", number(5), rules("{\"min\":1,\"max\":10}"));

        // WHEN the client sends 7.5
        ResultActions result = mockMvc.perform(updateOf(key, "7.5"));

        // THEN it is refused and the parameter keeps its version and value
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors", not(empty())));
        assertUntouched(key, 1, number(5));
    }

    @ParameterizedTest(name = "{0} above its maximum is refused")
    @CsvSource({"DECIMAL, 11.5", "INTEGER, 11"})
    @DisplayName("PUT above the declared maximum answers 400 with the field and the code in errors[]")
    void update_aboveMaximum_answers400WithTheErrorsContract(String valueType, String candidate) throws Exception {
        // GIVEN a definition of the type between 0 and 10
        JsonNode defaultValue = "DECIMAL".equals(valueType) ? objectMapper.getNodeFactory().numberNode(1.5) : number(1);
        String key = createDefinition(valueType, defaultValue, rules("{\"min\":0,\"max\":10}"));

        // WHEN
        ResultActions result = mockMvc.perform(updateOf(key, candidate));

        // THEN the refusal carries the errors[] contract
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].field").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].code").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].message", containsString("10")));
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);
    }

    // ------------------------------------------------------------------
    // PUT /parameters/{key}: the wrong type is refused for every value type
    // ------------------------------------------------------------------

    static Stream<Arguments> wrongTypeCases() {
        return Stream.of(
                Arguments.of("INTEGER", "1", "\"abc\""),
                Arguments.of("DECIMAL", "1.5", "\"abc\""),
                Arguments.of("BOOLEAN", "true", "\"yes\""),
                Arguments.of("STRING", "\"text\"", "12"),
                Arguments.of("ARRAY", "[\"a\"]", "\"not-a-list\""),
                Arguments.of("OBJECT", "{\"a\":1}", "\"not-an-object\""));
    }

    @ParameterizedTest(name = "{0} refuses {2}")
    @MethodSource("wrongTypeCases")
    @DisplayName("PUT with a value of another type answers 400 and the stored value does not move")
    void update_wrongType_answers400AndKeepsTheValue(String valueType, String defaultJson, String candidate)
            throws Exception {
        // GIVEN a definition of the type with no extra rules
        JsonNode defaultValue = objectMapper.readTree(defaultJson);
        String key = createDefinition(valueType, defaultValue, objectMapper.nullNode());

        // WHEN the client sends a value of another type
        ResultActions result = mockMvc.perform(updateOf(key, candidate));

        // THEN it is a 400 and the parameter keeps version 1 and its value
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        assertUntouched(key, 1, defaultValue);
    }

    // ------------------------------------------------------------------
    // PUT /parameters/{key}: business rules answer 422 and leave no trace
    // ------------------------------------------------------------------

    static Stream<Arguments> businessRuleCases() {
        return Stream.of(
                Arguments.of("PAR-09 with 11 levels", "PAR-09",
                        "{\"level_1\":0,\"level_2\":250,\"level_3\":600,\"level_4\":1100,\"level_5\":1800,"
                                + "\"level_6\":2800,\"level_7\":4200,\"level_8\":6000,\"level_9\":8500,"
                                + "\"level_10\":12000,\"level_11\":15000}",
                        "BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID"),
                Arguments.of("PAR-09 whose first level is not 0", "PAR-09",
                        "{\"level_1\":100,\"level_2\":250,\"level_3\":600}",
                        "BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID"),
                Arguments.of("PAR-09 with a gap in the level numbers", "PAR-09",
                        "{\"level_1\":0,\"level_2\":250,\"level_4\":600}",
                        "BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID"),
                Arguments.of("PAR-09 with a level that does not grow", "PAR-09",
                        "{\"level_1\":0,\"level_2\":250,\"level_3\":600,\"level_4\":1100,\"level_5\":1100,"
                                + "\"level_6\":2800,\"level_7\":4200,\"level_8\":6000,\"level_9\":8500,"
                                + "\"level_10\":12000}",
                        "BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID"),
                Arguments.of("PAR-01 with XP that goes down", "PAR-01",
                        "{\"easy\":500,\"medium\":250,\"hard\":100}",
                        "BACKOFFICE_PARAMETER_XP_NOT_INCREASING"),
                Arguments.of("PAR-01 without the hard difficulty", "PAR-01",
                        "{\"easy\":100,\"medium\":250}",
                        "BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("businessRuleCases")
    @DisplayName("PUT that breaks a business rule answers 422 and leaves no value, history or outbox trace")
    void update_businessRuleViolation_answers422AndLeavesNoTrace(String scenario, String key, String candidate,
                                                                 String expectedCode) throws Exception {
        // GIVEN a seeded parameter and what it holds today
        int versionBefore = count(VERSION_SQL, key);
        JsonNode valueBefore = storedJson(key);
        int historyBefore = count(COUNT_HISTORY_SQL, key);
        int outboxBefore = count(COUNT_OUTBOX_SQL, key);

        // WHEN an ADMIN sends the value that breaks the rule
        ResultActions result = mockMvc.perform(updateOf(key, candidate));

        // THEN it is a 422 with the domain code and the errors[] contract
        result.andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value(expectedCode))
                .andExpect(jsonPath("$.errors", not(empty())))
                .andExpect(jsonPath("$.errors[0].code").value(expectedCode));

        // THEN nothing moved: not the value, not the version, not the history, not the outbox
        assertThat(count(VERSION_SQL, key)).isEqualTo(versionBefore);
        assertSameJson(valueBefore, storedJson(key));
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(historyBefore);
        assertThat(count(COUNT_OUTBOX_SQL, key)).isEqualTo(outboxBefore);
    }

    @Test
    @DisplayName("PUT of PAR-12 with valid 10 lives answers 200, creates organization override and cleans up")
    void update_par12ValidBoundary10_answers200() throws Exception {
        try {
            // GIVEN PAR-12 as seeded
            int versionBefore = count(VERSION_SQL, "PAR-12");
            int outboxBefore = count(COUNT_OUTBOX_SQL, "PAR-12");

            // WHEN boundary value of 10 lives is sent to create an organization override
            ResultActions result = mockMvc.perform(updateOf("PAR-12", "{\"initial_lives\":10,\"max_lives\":10}"));

            // THEN it is accepted and returns next version
            result.andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(versionBefore + 1));

            // THEN organization override is persisted with the new value, while global parameter stays untouched
            assertSameJson(objectMapper.readTree("{\"initial_lives\":10,\"max_lives\":10}"),
                    objectMapper.readTree(jdbcTemplate.queryForObject(OVERRIDE_VALUE_SQL, String.class,
                            "PAR-12", TestOrganizations.ORGANIZATION_ID)));
            assertSameJson(objectMapper.readTree("{\"initial_lives\":3,\"max_lives\":3}"), storedJson("PAR-12"));
            assertThat(count(COUNT_OVERRIDE_HISTORY_SQL, "PAR-12")).isEqualTo(1);
            assertThat(count(COUNT_OUTBOX_SQL, "PAR-12")).isGreaterThan(outboxBefore);
        } finally {
            cleanPar12OrganizationState();
        }
    }

    @Test
    @DisplayName("PUT of PAR-12 with max lives 11 answers 400 ProblemDetail and persists nothing")
    void update_par12MaxLivesAbove10_answers400() throws Exception {
        // GIVEN PAR-12 as seeded
        int versionBefore = count(VERSION_SQL, "PAR-12");
        JsonNode valueBefore = storedJson("PAR-12");
        int overrideCountBefore = count("SELECT count(*) FROM administration.organization_parameter WHERE param_key = ?", "PAR-12");
        int outboxBefore = count(COUNT_OUTBOX_SQL, "PAR-12");

        // WHEN max_lives exceeding 10 is sent
        ResultActions result = mockMvc.perform(updateOf("PAR-12", "{\"initial_lives\":3,\"max_lives\":11}"));

        // THEN it is refused with 400 ProblemDetail and structured errors
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].field").value("value"))
                .andExpect(jsonPath("$.errors[0].code").value("BACKOFFICE_PARAMETER_VALUE_INVALID_FORMAT"));

        // THEN neither global parameter nor organization override nor outbox moved
        assertThat(count(VERSION_SQL, "PAR-12")).isEqualTo(versionBefore);
        assertSameJson(valueBefore, storedJson("PAR-12"));
        assertThat(count("SELECT count(*) FROM administration.organization_parameter WHERE param_key = ?", "PAR-12"))
                .isEqualTo(overrideCountBefore);
        assertThat(count(COUNT_OUTBOX_SQL, "PAR-12")).isEqualTo(outboxBefore);
    }

    @Test
    @DisplayName("PUT of PAR-12 with initial lives above max answers 400 ProblemDetail and persists nothing")
    void update_initialLivesAboveMax_answers400() throws Exception {
        // GIVEN PAR-12 as seeded
        int versionBefore = count(VERSION_SQL, "PAR-12");
        JsonNode valueBefore = storedJson("PAR-12");
        int overrideCountBefore = count("SELECT count(*) FROM administration.organization_parameter WHERE param_key = ?", "PAR-12");
        int outboxBefore = count(COUNT_OUTBOX_SQL, "PAR-12");

        // WHEN more initial lives than the maximum are sent
        ResultActions result = mockMvc.perform(updateOf("PAR-12", "{\"initial_lives\":5,\"max_lives\":3}"));

        // THEN it is refused with 400 ProblemDetail and structured errors
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].field").value("value"))
                .andExpect(jsonPath("$.errors[0].code").value("BACKOFFICE_PARAMETER_VALUE_INVALID_FORMAT"));

        // THEN neither global parameter nor organization override nor outbox moved
        assertThat(count(VERSION_SQL, "PAR-12")).isEqualTo(versionBefore);
        assertSameJson(valueBefore, storedJson("PAR-12"));
        assertThat(count("SELECT count(*) FROM administration.organization_parameter WHERE param_key = ?", "PAR-12"))
                .isEqualTo(overrideCountBefore);
        assertThat(count(COUNT_OUTBOX_SQL, "PAR-12")).isEqualTo(outboxBefore);
    }
    // ------------------------------------------------------------------
    // PUT /parameters/{key}: the doors around the strategy
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PUT of an unknown key answers 404 with the parameter not found code")
    void update_unknownKey_answers404() throws Exception {
        // GIVEN a key that is not in the registry
        // WHEN
        ResultActions result = mockMvc.perform(updateOf("PAR-999", "1"));

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_PARAMETER_NOT_FOUND"));
    }

    @ParameterizedTest(name = "{0} cannot change a parameter")
    @CsvSource({"PROFESSOR", "STUDENT"})
    @DisplayName("PUT as a role other than ADMIN answers 403 before the value is validated")
    void update_asRoleOtherThanAdmin_answers403(String role) throws Exception {
        // GIVEN a user that is not ADMIN, and a value that would be refused for its range
        int versionBefore = count(VERSION_SQL, "PAR-13");

        // WHEN
        ResultActions result = mockMvc.perform(inOrganization(asUser(put(BASE_URL + "/PAR-13"), role, userIdOf(role)))
                .header("Idempotency-Key", idempotencyKey())
                .content("{\"value\": 0}"));

        // THEN the refusal is the 403 of the role, not the 400 of the value
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertThat(count(VERSION_SQL, "PAR-13")).isEqualTo(versionBefore);
    }

    @Test
    @DisplayName("PUT without the Idempotency-Key header answers 400 and changes nothing")
    void update_withoutIdempotencyKey_answers400() throws Exception {
        // GIVEN an INTEGER definition between 1 and 10 whose default is 5
        String key = createDefinition("INTEGER", number(5), rules("{\"min\":1,\"max\":10}"));

        // WHEN the header is missing
        ResultActions result = mockMvc.perform(inOrganization(asAdmin(put(BASE_URL + "/" + key)))
                .content("{\"value\": 8}"));

        // THEN
        result.andExpect(status().isBadRequest());
        assertUntouched(key, 1, number(5));
    }

    // ------------------------------------------------------------------
    // POST /parameters/{key}/validate: answers 200 with valid=false
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST validate of a good value answers 200 with valid=true and the global version")
    void validate_goodValue_answers200Valid() throws Exception {
        // GIVEN PAR-13 as seeded
        int version = count(VERSION_SQL, "PAR-13");

        // WHEN a professor asks if 4 is acceptable
        ResultActions result = mockMvc.perform(validateOf("PAR-13", "4", "PROFESSOR"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.global_version").value(version));
    }

    @Test
    @DisplayName("POST validate of a PAR-09 curve with fewer than ten levels answers 200 with valid=true")
    void validate_levelCurveWithFewerLevels_answers200Valid() throws Exception {
        // GIVEN PAR-09 as seeded
        // WHEN a professor asks if a three-level curve is acceptable
        ResultActions result = mockMvc.perform(
                validateOf("PAR-09", "{\"level_1\":0,\"level_2\":250,\"level_3\":600}", "PROFESSOR"));

        // THEN it is a 200 that says yes: a level can be deleted
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    @DisplayName("POST validate of a value out of range answers 200 with valid=false, and persists nothing")
    void validate_outOfRange_answers200InvalidWithoutPersisting() throws Exception {
        // GIVEN PAR-13 as seeded
        int versionBefore = count(VERSION_SQL, "PAR-13");
        JsonNode valueBefore = storedJson("PAR-13");
        int historyBefore = count(COUNT_HISTORY_SQL, "PAR-13");
        int outboxBefore = count(COUNT_OUTBOX_SQL, "PAR-13");

        // WHEN a professor asks if 0 is acceptable
        ResultActions result = mockMvc.perform(validateOf("PAR-13", "0", "PROFESSOR"));

        // THEN it is a 200 that says no, with the error of the field
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("OUT_OF_RANGE"))
                .andExpect(jsonPath("$.global_version").value(versionBefore));
        // THEN a validation is read only
        assertThat(count(VERSION_SQL, "PAR-13")).isEqualTo(versionBefore);
        assertSameJson(valueBefore, storedJson("PAR-13"));
        assertThat(count(COUNT_HISTORY_SQL, "PAR-13")).isEqualTo(historyBefore);
        assertThat(count(COUNT_OUTBOX_SQL, "PAR-13")).isEqualTo(outboxBefore);
    }

    @Test
    @DisplayName("POST validate of a business rule violation tells Courses RULE_VIOLATION, the only code it knows")
    void validate_businessRuleViolation_answersRuleViolation() throws Exception {
        // GIVEN PAR-01 as seeded
        // WHEN XP that goes down is asked
        ResultActions result = mockMvc.perform(
                validateOf("PAR-01", "{\"easy\":500,\"medium\":250,\"hard\":100}", "ADMIN"));

        // THEN it is a 200 and the business code is translated for T02
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("RULE_VIOLATION"));
    }

    @ParameterizedTest(name = "{0} is not a course parameter")
    @CsvSource({"PAR-26", "PAR-15", "PAR-999"})
    @DisplayName("POST validate of a SYSTEM or unknown key answers 404")
    void validate_systemOrUnknownKey_answers404(String key) throws Exception {
        // GIVEN a key that is SYSTEM or does not exist
        // WHEN
        ResultActions result = mockMvc.perform(validateOf(key, "1", "ADMIN"));

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_PARAMETER_NOT_FOUND"));
    }

    @Test
    @DisplayName("POST validate as STUDENT answers 403")
    void validate_asStudent_answers403() throws Exception {
        // GIVEN a user whose role does not read parameters
        // WHEN
        ResultActions result = mockMvc.perform(validateOf("PAR-13", "4", "STUDENT"));

        // THEN
        result.andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Creates a definition through the real endpoint, owned by T12_BACKOFFICE and classified COURSE, so
     * it also has the global value that PUT changes.
     *
     * @param valueType one of the six value types
     * @param defaultValue factory default
     * @param validationRules rules of the definition, or a JSON null when there are none
     * @return the key of the new parameter
     */
    private String createDefinition(String valueType, JsonNode defaultValue, JsonNode validationRules)
            throws Exception {
        String key = CREATED_KEY_PREFIX + "val." + UUID.randomUUID().toString().substring(0, 8);
        ObjectNode request = objectMapper.createObjectNode();
        request.put("param_key", key);
        request.put("name", "Cross-test " + valueType);
        request.put("owner_microservice", "T12_BACKOFFICE");
        request.put("parameter_type", "COURSE");
        request.put("value_type", valueType);
        request.set("default_value", defaultValue);
        request.set("validation_rules", validationRules);
        mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()))
                .andExpect(status().isCreated());
        ownInOrganization(key);
        return key;
    }

    /**
     * Makes a definition created by the platform endpoint organization-owned, so this
     * organization can override it, the way V166/V167 classify the catalog.
     *
     * @param key definition key created through the endpoint
     */
    private void ownInOrganization(String key) {
        jdbcTemplate.update("INSERT INTO administration.organization_parameter_definition"
                + " (organization_id, param_key, name, description, owner_microservice, parameter_type,"
                + " value_type, validation_rules, default_value, status, origin, created_at, created_by)"
                + " SELECT ?, d.param_key, d.name, d.description, d.owner_microservice, d.parameter_type,"
                + " d.value_type, d.validation_rules, d.default_value, 'ACTIVE', 'MANUAL', now(), 'test'"
                + " FROM administration.parameter_definition d WHERE d.param_key = ?",
                TestOrganizations.ORGANIZATION_ID, key);
        jdbcTemplate.update("UPDATE administration.parameter_definition SET scope = 'ORGANIZATION'"
                + " WHERE param_key = ?", key);
    }


    private MockHttpServletRequestBuilder updateOf(String key, String valueJson) {
        return inOrganization(asAdmin(put(BASE_URL + "/" + key)))
                .header("Idempotency-Key", idempotencyKey())
                .content("{\"value\": " + valueJson + ", \"reason\": \"Cross-testing S3-02\"}");
    }

    private MockHttpServletRequestBuilder validateOf(String key, String valueJson, String role) {
        return inOrganization(asUser(post(BASE_URL + "/" + key + "/validate"), role, userIdOf(role)))
                .content("{\"value\": " + valueJson + "}");
    }

    private static String idempotencyKey() {
        return "idem-" + UUID.randomUUID();
    }

    /** Checks that a refused update left the parameter with the version and the value it had. */
    private void assertUntouched(String key, int version, JsonNode value) throws IOException {
        assertThat(count(VERSION_SQL, key)).isEqualTo(version);
        assertSameJson(value, storedJson(key));
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);
    }

    private JsonNode number(int value) {
        return objectMapper.getNodeFactory().numberNode(value);
    }

    private JsonNode rules(String json) throws IOException {
        return objectMapper.readTree(json);
    }

    /** Reads the stored global value as JSON. */
    private JsonNode storedJson(String key) throws IOException {
        String stored = jdbcTemplate.queryForObject(STORED_VALUE_SQL, String.class, key);
        return stored == null ? objectMapper.nullNode() : objectMapper.readTree(stored);
    }

    private int count(String sql, String key) {
        Integer total = jdbcTemplate.queryForObject(sql, Integer.class, key);
        return total == null ? 0 : total;
    }

    /** Compares two JSON values ignoring the order of the object fields but not the number types. */
    private static void assertSameJson(JsonNode expected, JsonNode actual) {
        assertThat(actual.equals(expected)).as("JSON expected %s but was %s", expected, actual).isTrue();
    }

    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder builder) {
        return asUser(builder, "ADMIN", ADMIN_ID);
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder builder, String role,
                                                        String userId) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", role);
    }

    /** Overrides and their validation are organization operations: the Gateway forwards the organization. */
    private static MockHttpServletRequestBuilder inOrganization(MockHttpServletRequestBuilder builder) {
        return builder.header(OrganizationContext.ORGANIZATION_HEADER,
                TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static String userIdOf(String role) {
        return UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase()).getBytes(StandardCharsets.UTF_8)).toString();
    }
}
