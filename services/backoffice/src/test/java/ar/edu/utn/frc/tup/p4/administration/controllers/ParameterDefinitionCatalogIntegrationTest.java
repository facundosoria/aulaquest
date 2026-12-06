package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Damian's S3-01 (V35 and the definition entity), S3-03 (POST /parameters and
 * GET /parameters/definitions, BE #193) and S3-07 (creation drawer, FE #817) on a real PostgreSQL
 * migrated by Flyway. It checks what the mock-based tests cannot see: the V35 seed against the
 * validation strategies and the CHECK constraints of the database, the definition endpoints through
 * the real Spring Security chain, the JSONB round trip of every value type, and the contract between
 * the payloads that the front-end drawer builds and the endpoint that receives them.
 * The event, the rollback, the concurrent creation and the 403 of the other roles on
 * POST /parameters are covered by the cross-testing of S3-04 and are not repeated here.
 * Every test removes the rows it created (keys that start with "it."), so each one sees the seed only.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestConstructor(autowireMode = AutowireMode.ALL)
@DisplayName("S3-01 / S3-03 / S3-07 parameter definition catalog on PostgreSQL (cross-testing Damian)")
class ParameterDefinitionCatalogIntegrationTest {

    /** Real PostgreSQL, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static final String BASE_URL = "/api/backoffice/parameters";
    private static final String DEFINITIONS_URL = BASE_URL + "/definitions";
    private static final String LEGACY_DEFINITIONS_URL = "/api/administration/parameters/definitions";
    private static final String ADMIN_ID = "9fe0680a-9076-5d7c-bf29-b82f550ca80f";
    private static final String CREATED_KEY_PREFIX = "it.";
    private static final String FORBIDDEN_MESSAGE = "Access denied: insufficient permissions";
    private static final String UNAUTHORIZED_MESSAGE = "Missing or invalid credentials";
    /** The gateway grants ROLE_MS only when the MS token is present in X-Service-Scopes, in any position. */
    private static final String READ_SCOPE = "MS,backoffice.parameters.read";
    /** V35 backfills 24 definitions and V43 adds PAR-27. */
    private static final int SEEDED_DEFINITIONS = 25;

    /** PostgreSQL SQLSTATE codes of the integrity violations under test. */
    private static final String CHECK_VIOLATION = "23514";
    private static final String NOT_NULL_VIOLATION = "23502";
    private static final String UNIQUE_VIOLATION = "23505";

    /** Owners that the drawer offers, with the consumer code that the global parameter must carry. */
    private static final Map<String, String> DRAWER_OWNERS = Map.of(
            "T01_USERS", "T01",
            "T02_COURSES", "T02",
            "T03_CHALLENGES", "T03",
            "T05_PRACTICES", "T05",
            "T07_LLM", "T07",
            "T08_ACCOUNTING", "T08",
            "T09_MARKET", "T09",
            "T10_ROADMAP", "T10",
            "T12_BACKOFFICE", "T12");

    private static final String COUNT_DEFINITION_SQL =
            "SELECT count(*) FROM administration.parameter_definition WHERE param_key = ?";
    private static final String COUNT_HISTORY_SQL =
            "SELECT count(*) FROM administration.global_parameter_history WHERE param_key = ?";
    private static final String STORED_OVERRIDE_SQL =
            "SELECT value::text FROM administration.organization_parameter WHERE param_key = ?";
    private static final String COUNT_ORGANIZATION_HISTORY_SQL =
            "SELECT count(*) FROM administration.organization_parameter_history WHERE param_key = ?";
    private static final String STORED_DEFAULT_SQL =
            "SELECT default_value::text FROM administration.parameter_definition WHERE param_key = ?";
    private static final String STORED_RULES_SQL =
            "SELECT validation_rules::text FROM administration.parameter_definition WHERE param_key = ?";
    private static final String STORED_VALUE_SQL =
            "SELECT value::text FROM administration.global_parameter WHERE param_key = ?";
    private static final String INSERT_DEFINITION_SQL = "INSERT INTO administration.parameter_definition"
            + " (param_key, name, owner_microservice, parameter_type, value_type, default_value, status, created_by)"
            + " VALUES (?, 'Check probe', 'T12_BACKOFFICE', ?, ?, CAST('1' AS jsonb), ?, 'cross-test')";

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ParameterValidationService parameterValidationService;
    private final ParameterDefinitionRepository parameterDefinitionRepository;
    private final GlobalParameterRepository globalParameterRepository;

    private MockMvc mockMvc;

    ParameterDefinitionCatalogIntegrationTest(WebApplicationContext webApplicationContext,
                                              JdbcTemplate jdbcTemplate,
                                              ObjectMapper objectMapper,
                                              ParameterValidationService parameterValidationService,
                                              ParameterDefinitionRepository parameterDefinitionRepository,
                                              GlobalParameterRepository globalParameterRepository) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.parameterValidationService = parameterValidationService;
        this.parameterDefinitionRepository = parameterDefinitionRepository;
        this.globalParameterRepository = globalParameterRepository;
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
    }

    // ------------------------------------------------------------------
    // S3-01: V35 seed and constraints
    // ------------------------------------------------------------------

    @Test
    @DisplayName("V35 leaves no global parameter without a definition and no definition without a global value")
    void migrate_v35_leavesNoParameterWithoutItsCounterpart() {
        // GIVEN the schema migrated by Flyway on PostgreSQL
        // WHEN
        List<String> withoutDefinition = jdbcTemplate.queryForList(
                "SELECT g.param_key FROM administration.global_parameter g"
                        + " LEFT JOIN administration.parameter_definition d ON d.param_key = g.param_key"
                        + " WHERE d.param_key IS NULL ORDER BY g.param_key", String.class);
        List<String> withoutGlobalValue = jdbcTemplate.queryForList(
                "SELECT d.param_key FROM administration.parameter_definition d"
                        + " LEFT JOIN administration.global_parameter g ON g.param_key = d.param_key"
                        + " WHERE g.param_key IS NULL ORDER BY d.param_key", String.class);

        // THEN every global parameter has its definition and every definition its global value: since V166
        // PAR-26 keeps its platform row with an empty (unrestricted) list, and each organization its override.
        assertThat(withoutDefinition).as("global parameters without a definition").isEmpty();
        assertThat(withoutGlobalValue).as("definitions without a global parameter").isEmpty();
    }

    @Test
    @DisplayName("V35 classifies each parameter and its value type the same way in both tables")
    void migrate_v35_agreesOnParameterTypeAndValueTypeAcrossTables() {
        // GIVEN the schema migrated by Flyway on PostgreSQL
        // WHEN
        List<String> mismatches = jdbcTemplate.queryForList(
                "SELECT g.param_key || ' global=' || g.parameter_type || '/' || g.value_type"
                        + " || ' definition=' || d.parameter_type || '/' || d.value_type"
                        + " FROM administration.global_parameter g"
                        + " JOIN administration.parameter_definition d ON d.param_key = g.param_key"
                        + " WHERE g.parameter_type IS DISTINCT FROM d.parameter_type"
                        + " OR g.value_type IS DISTINCT FROM d.value_type ORDER BY g.param_key", String.class);

        // THEN
        assertThat(mismatches).as("parameters classified differently in global_parameter and parameter_definition")
                .isEmpty();
    }

    @Test
    @DisplayName("Every seeded default value passes the rules of its own definition")
    void validate_everySeededDefaultValue_passesItsOwnDefinitionRules() {
        // GIVEN the definitions backfilled by V35 and V43
        List<String> rejected = new ArrayList<>();

        // WHEN each default is validated by the real strategies
        for (ParameterDefinition definition : parameterDefinitionRepository.findAll()) {
            ValidationResult result = parameterValidationService.validate(definition, definition.getDefaultValue());
            if (!result.isValid()) {
                rejected.add(definition.getParamKey() + " " + result.getErrors());
            }
        }

        // THEN
        assertThat(rejected).as("defaults rejected by their own rules").isEmpty();
    }

    @Test
    @DisplayName("Every current global value passes the rules of its definition")
    void validate_everyCurrentGlobalValue_passesItsDefinitionRules() {
        // GIVEN the global values left by every migration up to the latest one
        Map<String, ParameterDefinition> definitions = new HashMap<>();
        for (ParameterDefinition definition : parameterDefinitionRepository.findAll()) {
            definitions.put(definition.getParamKey(), definition);
        }
        List<String> rejected = new ArrayList<>();

        // WHEN each value is validated against its definition; a missing definition counts as a rejection
        for (GlobalParameter parameter : globalParameterRepository.findAll()) {
            ParameterDefinition definition = definitions.get(parameter.getParamKey());
            if (definition == null) {
                rejected.add(parameter.getParamKey() + " has no definition");
            } else {
                ValidationResult result = parameterValidationService.validate(definition, parameter.getValue());
                if (!result.isValid()) {
                    rejected.add(parameter.getParamKey() + " " + result.getErrors());
                }
            }
        }

        // THEN
        assertThat(rejected).as("current values rejected by their definition").isEmpty();
    }

    @Test
    @DisplayName("Seeded owners use the same names that the creation drawer offers")
    void migrate_v35_usesOwnerNamesOfTheCreationDrawer() {
        // GIVEN the owners of the PAR-xx definitions seeded by Flyway
        List<String> seededOwners = jdbcTemplate.queryForList(
                "SELECT DISTINCT owner_microservice FROM administration.parameter_definition"
                        + " WHERE param_key LIKE 'PAR-%' ORDER BY 1", String.class);

        // WHEN / THEN every one of them is an option of the drawer
        assertThat(seededOwners).as("seeded owners missing from OWNER_MICROSERVICE_KEYS of the front-end")
                .isSubsetOf(DRAWER_OWNERS.keySet());
    }

    @ParameterizedTest(name = "{0} / {1} / {2} breaks {3}")
    @CsvSource({"OTHER,INTEGER,ACTIVE,parameter_type_check", "COURSE,LIST,ACTIVE,value_type_check",
            "COURSE,INTEGER,DRAFT,status_check"})
    @DisplayName("parameter_definition rejects values outside the CHECK domains and names the constraint")
    void insertDefinition_outsideTheCheckDomain_breaksTheMatchingCheck(String parameterType, String valueType,
                                                                       String status, String constraint) {
        // GIVEN a key that does not exist and one invalid column
        String key = uniqueKey("it.check.");

        // WHEN / THEN the database refuses the row because of that column only
        assertThatThrownBy(() -> jdbcTemplate.update(INSERT_DEFINITION_SQL, key, parameterType, valueType, status))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint)
                .satisfies(thrown -> assertThat(sqlStateOf(thrown)).isEqualTo(CHECK_VIOLATION));
        assertThat(count(COUNT_DEFINITION_SQL, key)).isZero();
    }

    @Test
    @DisplayName("parameter_definition refuses a missing default value through its NOT NULL")
    void insertDefinition_withoutDefaultValue_breaksNotNull() {
        // GIVEN a row whose default_value is NULL
        String key = uniqueKey("it.notnull.");

        // WHEN / THEN
        assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO administration.parameter_definition"
                + " (param_key, name, owner_microservice, parameter_type, value_type, default_value, created_by)"
                + " VALUES (?, 'Null probe', 'T12_BACKOFFICE', 'COURSE', 'INTEGER', NULL, 'cross-test')", key))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("default_value")
                .satisfies(thrown -> assertThat(sqlStateOf(thrown)).isEqualTo(NOT_NULL_VIOLATION));
        assertThat(count(COUNT_DEFINITION_SQL, key)).isZero();
    }

    @Test
    @DisplayName("parameter_definition refuses a repeated key through its primary key")
    void insertDefinition_withSeededKey_breaksPrimaryKey() {
        // GIVEN PAR-13, which V35 already seeded
        // WHEN / THEN
        assertThatThrownBy(() -> jdbcTemplate.update(INSERT_DEFINITION_SQL, "PAR-13", "COURSE", "INTEGER", "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("parameter_definition_pkey")
                .satisfies(thrown -> assertThat(sqlStateOf(thrown)).isEqualTo(UNIQUE_VIOLATION));
        assertThat(count(COUNT_DEFINITION_SQL, "PAR-13")).isEqualTo(1);
    }

    @Test
    @DisplayName("global_parameter refuses a parameter_type outside COURSE and SYSTEM and keeps its row")
    void updateGlobalParameter_withUnknownParameterType_breaksTheCheck() {
        // GIVEN PAR-13 classified by V35
        // WHEN / THEN
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE administration.global_parameter SET parameter_type = 'OTHER' WHERE param_key = 'PAR-13'"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("parameter_type_check")
                .satisfies(thrown -> assertThat(sqlStateOf(thrown)).isEqualTo(CHECK_VIOLATION));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT parameter_type FROM administration.global_parameter WHERE param_key = 'PAR-13'",
                String.class)).isEqualTo("COURSE");
    }

    // ------------------------------------------------------------------
    // S3-03: GET /parameters/definitions through the real security chain
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET /parameters/definitions as ADMIN lists exactly the seeded definitions with the documented fields")
    void getDefinitions_asAdmin_listsSeededDefinitionsWithDocumentedFields() throws Exception {
        // GIVEN the seed of V35 and V43, and nothing else
        // WHEN
        MvcResult result = mockMvc.perform(asUser(get(DEFINITIONS_URL), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk())
                .andReturn();

        // THEN the list carries the seeded definitions
        JsonNode body = body(result);
        assertThat(body.isArray()).isTrue();
        assertThat(body.size()).isEqualTo(SEEDED_DEFINITIONS);

        // THEN PAR-12 shows all the fields in snake_case with the values of V35
        JsonNode par12 = findByKey(body, "param_key", "PAR-12");
        assertThat(fieldNames(par12)).containsExactlyInAnyOrder("param_key", "name", "description",
                "owner_microservice", "parameter_type", "value_type", "validation_rules", "default_value",
                "status", "created_at", "created_by", "origin", "readiness", "dynamic", "drift", "scope");
        assertThat(par12.get("owner_microservice").asText()).isEqualTo("T08_ACCOUNTING");
        assertThat(par12.get("parameter_type").asText()).isEqualTo("COURSE");
        assertThat(par12.get("value_type").asText()).isEqualTo("OBJECT");
        assertThat(par12.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(par12.get("created_by").asText()).isEqualTo("SYSTEM_SEED");
        assertThat(par12.get("validation_rules").get("rule").asText()).isEqualTo("lives");
        assertThat(par12.get("default_value").get("initial_lives").asInt()).isEqualTo(3);
        assertThat(par12.get("created_at").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?");
    }

    @ParameterizedTest(name = "{0} reads the catalog")
    @CsvSource({"ADMIN", "PROFESSOR"})
    @DisplayName("GET /parameters/definitions answers 200 to the roles that read parameters")
    void getDefinitions_asRoleWithReadAccess_answers200(String role) throws Exception {
        // GIVEN a user with a role that reads parameters
        // WHEN
        ResultActions result = mockMvc.perform(asUser(get(DEFINITIONS_URL), role, UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString()));

        // THEN
        result.andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0} is refused")
    @CsvSource({"STUDENT", "GESTOR"})
    @DisplayName("GET /parameters/definitions answers 403 with the ErrorApi contract to the other roles")
    void getDefinitions_asRoleWithoutReadAccess_answers403(String role) throws Exception {
        // GIVEN a user whose role does not read parameters
        // WHEN
        ResultActions result = mockMvc.perform(asUser(get(DEFINITIONS_URL), role, UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString()));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
    }

    @Test
    @DisplayName("GET /parameters/definitions answers 200 to a service with the MS role and the read scope")
    void getDefinitions_asServiceWithReadScope_answers200() throws Exception {
        // GIVEN a service that holds MS and backoffice.parameters.read
        // WHEN
        ResultActions result = mockMvc.perform(asService(get(DEFINITIONS_URL), READ_SCOPE));

        // THEN
        result.andExpect(status().isOk());
    }

    @ParameterizedTest(name = "scopes \"{0}\" are refused")
    @ValueSource(strings = {"MS,courses.read", "backoffice.parameters.read"})
    @DisplayName("GET /parameters/definitions answers 403 to a service missing the MS role or the read scope")
    void getDefinitions_asServiceWithoutBothRoleAndScope_answers403(String scopes) throws Exception {
        // GIVEN a service with the MS role but another scope, or with the read scope but no MS role
        // WHEN
        ResultActions result = mockMvc.perform(asService(get(DEFINITIONS_URL), scopes));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
    }

    @Test
    @DisplayName("GET /parameters/definitions without the Gateway headers answers 401 with the ErrorApi contract")
    void getDefinitions_withoutGatewayHeaders_answers401() throws Exception {
        // GIVEN a request that did not go through the Gateway
        // WHEN
        ResultActions result = mockMvc.perform(get(DEFINITIONS_URL));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
    }

    @Test
    @DisplayName("GET /parameters/definitions/{key} returns PAR-26 as an empty SYSTEM array with its rule")
    void getDefinitionByKey_seededSystemArray_returnsItsMetadata() throws Exception {
        // GIVEN PAR-26 seeded as a SYSTEM array
        // WHEN
        ResultActions result = mockMvc.perform(asUser(get(DEFINITIONS_URL + "/PAR-26"), "PROFESSOR", "2b9a2856-bab8-55fd-a369-2029ebe45851"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.param_key").value("PAR-26"))
                .andExpect(jsonPath("$.parameter_type").value("SYSTEM"))
                .andExpect(jsonPath("$.value_type").value("ARRAY"))
                .andExpect(jsonPath("$.validation_rules.rule").value("email_domains"))
                .andExpect(jsonPath("$.default_value").isEmpty());
    }

    @Test
    @DisplayName("GET /parameters/definitions/{key} answers 404 with the ErrorApi contract for an unknown key")
    void getDefinitionByKey_unknownKey_answers404WithErrorApi() throws Exception {
        // GIVEN a key that is not in the catalog
        // WHEN
        ResultActions result = mockMvc.perform(asUser(get(DEFINITIONS_URL + "/it.unknown.key"), "ADMIN", ADMIN_ID));

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.message", containsString("it.unknown.key")))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("GET /api/administration/parameters/definitions serves the same catalog as the private path")
    void getDefinitions_throughLegacyAdministrationPath_servesTheCatalog() throws Exception {
        // GIVEN the second mapping of the controller
        // WHEN
        ResultActions result = mockMvc.perform(asUser(get(LEGACY_DEFINITIONS_URL + "/PAR-13"), "ADMIN", ADMIN_ID));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.param_key").value("PAR-13"));
    }

    // ------------------------------------------------------------------
    // S3-03 / S3-07: POST /parameters with the payloads of the drawer
    // ------------------------------------------------------------------

    static Stream<Arguments> drawerPayloads() {
        return Stream.of(
                Arguments.of("INTEGER", "7", "{\"min\":1,\"max\":10}"),
                Arguments.of("DECIMAL", "2.5", "{\"min\":0,\"max\":10}"),
                Arguments.of("DECIMAL", "0.1", "{\"min\":0,\"max\":1}"),
                Arguments.of("BOOLEAN", "true", null),
                Arguments.of("STRING", "\"hello\"", null),
                Arguments.of("OBJECT", "{\"easy\":1,\"hard\":3}", null),
                Arguments.of("ARRAY", "[\"a\",\"b\"]", "{\"min_items\":1,\"max_items\":3}"));
    }

    @ParameterizedTest(name = "{0} default {1} with rules {2}")
    @MethodSource("drawerPayloads")
    @DisplayName("POST /parameters stores the payload of the drawer and returns it unchanged from every read")
    void createDefinition_withDrawerPayload_roundTripsTheJsonbValues(String valueType, String defaultJson,
                                                                     String rulesJson) throws Exception {
        // GIVEN the exact shape the drawer emits: no description, explicit null rules when there are none
        String key = uniqueKey("it.drawer." + valueType.toLowerCase() + ".");
        JsonNode expectedDefault = objectMapper.readTree(defaultJson);
        JsonNode expectedRules = rulesJson == null ? objectMapper.nullNode() : objectMapper.readTree(rulesJson);
        ObjectNode request = drawerPayload(key, valueType, expectedDefault, expectedRules);

        // WHEN
        MvcResult created = mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()))
                .andExpect(status().isCreated())
                .andReturn();

        // THEN the response gives back the default and the rules as they were sent, rules null included
        JsonNode response = body(created);
        assertSameJson(expectedDefault, response.get("default_value"));
        assertThat(response.has("validation_rules")).as("validation_rules in the POST response").isTrue();
        assertSameJson(expectedRules, response.get("validation_rules"));

        // THEN PostgreSQL stores the same JSON in the definition (default and rules) and in the global value
        assertSameJson(expectedDefault, storedJson(STORED_DEFAULT_SQL, key));
        assertSameJson(expectedRules, storedJson(STORED_RULES_SQL, key));
        assertSameJson(expectedDefault, storedJson(STORED_VALUE_SQL, key));
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);

        // THEN both read endpoints serve the same values
        JsonNode definition = body(mockMvc.perform(asUser(get(DEFINITIONS_URL + "/" + key), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk()).andReturn());
        assertSameJson(expectedDefault, definition.get("default_value"));
        assertThat(definition.has("validation_rules")).as("validation_rules in GET /definitions/{key}").isTrue();
        assertSameJson(expectedRules, definition.get("validation_rules"));
        JsonNode current = body(mockMvc.perform(asService(get(BASE_URL + "/" + key), READ_SCOPE))
                .andExpect(status().isOk()).andReturn());
        assertSameJson(expectedDefault, current.get("value"));
        assertThat(current.get("version").asInt()).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0} of {1} characters is accepted")
    @CsvSource({"param_key,50", "name,100", "description,5000"})
    @DisplayName("POST /parameters accepts each field at the column width of V35")
    void createDefinition_atFieldLengthLimit_answers201(String field, int length) throws Exception {
        // GIVEN a valid request whose field has exactly the length of its column
        String key = lengthKey(field, length);
        ObjectNode request = requestWithFieldOfLength(key, field, length);

        // WHEN
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()));

        // THEN
        result.andExpect(status().isCreated());
        assertThat(count(COUNT_DEFINITION_SQL, key)).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0} of {1} characters is rejected")
    @CsvSource({"param_key,51", "name,101", "owner_microservice,51"})
    @DisplayName("POST /parameters rejects with 400 naming the field when it is one character over its width")
    void createDefinition_overFieldLengthLimit_answers400NamingTheField(String field, int length) throws Exception {
        // GIVEN a valid request whose field is one character longer than its column
        String key = lengthKey(field, length);
        ObjectNode request = requestWithFieldOfLength(key, field, length);

        // WHEN
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString(field)));
        assertThat(count(COUNT_DEFINITION_SQL, key)).isZero();
    }

    static Stream<Arguments> invalidFields() {
        return Stream.of(
                Arguments.of("param_key", "has space"),
                Arguments.of("name", "   "),
                Arguments.of("value_type", "LIST"),
                Arguments.of("default_value", null));
    }

    @ParameterizedTest(name = "{0}={1} is rejected")
    @MethodSource("invalidFields")
    @DisplayName("POST /parameters rejects with 400 naming the field when the drawer sends it invalid")
    void createDefinition_withInvalidField_answers400NamingTheField(String field, String value) throws Exception {
        // GIVEN a valid request with one field replaced by an invalid value
        String key = uniqueKey("it.invalid.");
        ObjectNode request = drawerPayload(key, "INTEGER", objectMapper.getNodeFactory().numberNode(5),
                objectMapper.nullNode());
        if (value == null) {
            request.putNull(field);
        } else {
            request.put(field, value);
        }

        // WHEN
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()));

        // THEN nothing is stored under either key
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString(field)));
        assertThat(count(COUNT_DEFINITION_SQL, key)).isZero();
        assertThat(count(COUNT_DEFINITION_SQL, "param_key".equals(field) ? value : key)).isZero();
    }

    @Test
    @DisplayName("POST /parameters with the ADMIN role but no X-User-Id answers 401 because the filter authenticates nobody")
    void createDefinition_adminRoleWithoutUserId_isNotAuthenticated() throws Exception {
        // GIVEN a role header without identity: the Gateway filter registers no principal, so the request
        // never reaches the service (which would otherwise fall back to SYSTEM as the author)
        String key = uniqueKey("it.noactor.");
        ObjectNode request = drawerPayload(key, "INTEGER", objectMapper.getNodeFactory().numberNode(5),
                objectMapper.nullNode());

        // WHEN
        ResultActions result = mockMvc.perform(post(BASE_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Roles", "ADMIN")
                .content(request.toString()));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
        assertThat(count(COUNT_DEFINITION_SQL, key)).isZero();
    }

    static Stream<Arguments> drawerOwners() {
        return DRAWER_OWNERS.entrySet().stream().map(entry -> Arguments.of(entry.getKey(), entry.getValue()));
    }

    @ParameterizedTest(name = "{0} is served to the consumers with the short code {1}")
    @MethodSource("drawerOwners")
    @DisplayName("POST /parameters accepts every owner of the drawer and GET /parameters/{key} lists its short code")
    void createDefinition_withEachDrawerOwner_exposesItsShortCodeAsConsumer(String owner,
                                                                           String shortCode) throws Exception {
        // GIVEN a definition owned by one of the nine modules that the drawer offers
        String key = uniqueKey("it.owner.");
        ObjectNode request = drawerPayload(key, "INTEGER", objectMapper.getNodeFactory().numberNode(5),
                objectMapper.nullNode());
        request.put("owner_microservice", owner);

        // WHEN
        mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()))
                .andExpect(status().isCreated());
        ResultActions result = mockMvc.perform(asService(get(BASE_URL + "/" + key), READ_SCOPE));

        // THEN the consumer endpoint shows the confirmed parameter at version 1 with the short code
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value(key))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.value_type").value("INTEGER"))
                .andExpect(jsonPath("$.parameter_type").value("COURSE"))
                .andExpect(jsonPath("$.consumers[0]").value(shortCode));
    }

    @Test
    @DisplayName("A created definition shows up in GET /parameters, the list that other modules consume")
    void createDefinition_thenListParameters_includesTheNewParameter() throws Exception {
        // GIVEN a created definition
        String key = uniqueKey("it.list.");
        ObjectNode request = drawerPayload(key, "INTEGER", objectMapper.getNodeFactory().numberNode(5),
                objectMapper.nullNode());
        mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString())).andExpect(status().isCreated());

        // WHEN
        // (the list is paginated, so the pages are walked until the new key shows up)
        JsonNode entry = null;
        int totalPages = 1;
        for (int page = 0; page < totalPages && entry == null; page++) {
            MvcResult list = mockMvc.perform(asService(get(BASE_URL), READ_SCOPE)
                            .param("page", String.valueOf(page)).param("size", "100"))
                    .andExpect(status().isOk()).andReturn();
            JsonNode envelope = body(list);
            totalPages = envelope.path("total_pages").asInt();
            for (JsonNode candidate : envelope.path("content")) {
                if (key.equals(candidate.path("key").asText())) {
                    entry = candidate;
                }
            }
        }

        // THEN
        assertThat(entry).as("entry %s in the paginated list", key).isNotNull();
        assertThat(entry.get("value").asInt()).isEqualTo(5);
        assertThat(entry.get("version").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("A consumer reading the bare array gets exactly the entries of every page of the envelope")
    void listParameters_bareArrayAndAllPages_holdTheSameEntriesInOrder() throws Exception {
        // GIVEN a catalog with one more definition, read by a consumer service
        String key = uniqueKey("it.pages.");
        ObjectNode request = drawerPayload(key, "INTEGER", objectMapper.getNodeFactory().numberNode(7),
                objectMapper.nullNode());
        mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString())).andExpect(status().isCreated());

        // WHEN the consumer reads the array, then walks every page of size 3
        JsonNode array = body(mockMvc.perform(asService(get(BASE_URL), READ_SCOPE))
                .andExpect(status().isOk()).andReturn());
        List<JsonNode> walked = new ArrayList<>();
        int totalPages = 1;
        long totalElements = -1;
        for (int page = 0; page < totalPages; page++) {
            JsonNode envelope = body(mockMvc.perform(asService(get(BASE_URL), READ_SCOPE)
                            .param("page", String.valueOf(page)).param("size", "3"))
                    .andExpect(status().isOk()).andReturn());
            totalPages = envelope.path("total_pages").asInt();
            totalElements = envelope.path("total_elements").asLong();
            envelope.path("content").forEach(walked::add);
        }

        // THEN nothing is lost, repeated or reordered between both shapes, over several pages
        assertThat(array.isArray()).isTrue();
        assertThat(totalPages).isGreaterThan(1);
        assertThat(totalElements).isEqualTo(array.size());
        assertThat(walked).containsExactlyElementsOf(array);
        assertThat(walked).anySatisfy(entry -> assertThat(entry.path("key").asText()).isEqualTo(key));
    }

    @Test
    @DisplayName("The rules declared at creation decide the later value changes of the parameter")
    void updateValue_afterCreation_followsTheRulesOfTheDefinition() throws Exception {
        // GIVEN an INTEGER definition between 1 and 10 whose default is 5
        String key = uniqueKey("it.rules.");
        ObjectNode request = drawerPayload(key, "INTEGER", objectMapper.getNodeFactory().numberNode(5),
                objectMapper.readTree("{\"min\":1,\"max\":10}"));
        mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString())).andExpect(status().isCreated());
        ownInOrganization(key);

        // WHEN an ADMIN tries a value above the declared maximum
        ResultActions refused = mockMvc.perform(asAdminOfOrganization(put(BASE_URL + "/" + key))
                .header("Idempotency-Key", "idem-" + UUID.randomUUID())
                .content("{\"value\": 11, \"reason\": \"Cross-testing S3-03\"}"));

        // THEN it is refused for the range and the parameter keeps version 1 and value 5
        refused.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("10")));
        assertSameJson(objectMapper.getNodeFactory().numberNode(5), storedJson(STORED_VALUE_SQL, key));
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);

        // WHEN the same ADMIN sends a value inside the range
        ResultActions accepted = mockMvc.perform(asAdminOfOrganization(put(BASE_URL + "/" + key))
                .header("Idempotency-Key", "idem-" + UUID.randomUUID())
                .content("{\"value\": 8, \"reason\": \"Cross-testing S3-03\"}"));

        // THEN the organization override is written and the shared default keeps its value and history
        accepted.andExpect(status().isOk());
        assertSameJson(objectMapper.getNodeFactory().numberNode(8), storedJson(STORED_OVERRIDE_SQL, key));
        assertSameJson(objectMapper.getNodeFactory().numberNode(5), storedJson(STORED_VALUE_SQL, key));
        assertThat(count(COUNT_ORGANIZATION_HISTORY_SQL, key)).isEqualTo(1);
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);
    }

    @Test
    @DisplayName("GET /parameters/PAR-18 answers 200 with value 5 and consumer T02 to a service with MS and backoffice.parameters.read")
    void getParameter_par18AsServiceWithReadScope_answers200() throws Exception {
        // GIVEN a service that holds MS and backoffice.parameters.read
        // WHEN
        ResultActions result = mockMvc.perform(asService(get(BASE_URL + "/PAR-18"), READ_SCOPE));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("PAR-18"))
                .andExpect(jsonPath("$.value").value(5))
                .andExpect(jsonPath("$.consumers[0]").value("T02"));
    }

    @Test
    @DisplayName("GET /api/administration/parameters/PAR-18 answers 200 with value 5 and consumer T02 to a service with MS and backoffice.parameters.read")
    void getParameter_legacyRoutePar18AsServiceWithReadScope_answers200() throws Exception {
        // GIVEN a service that holds MS and backoffice.parameters.read
        // WHEN
        ResultActions result = mockMvc.perform(asService(get("/api/administration/parameters/PAR-18"), READ_SCOPE));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("PAR-18"))
                .andExpect(jsonPath("$.value").value(5))
                .andExpect(jsonPath("$.consumers[0]").value("T02"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Builds the request the creation drawer emits: it never sends a description when the field is
     * empty and it sends an explicit null when the type has no rules.
     *
     * @param key parameter key
     * @param valueType one of the six value types
     * @param defaultValue factory default
     * @param rules validation rules, or a JSON null when there are none
     * @return the request body, owned by T12_BACKOFFICE and classified COURSE
     */
    private ObjectNode drawerPayload(String key, String valueType, JsonNode defaultValue, JsonNode rules) {
        ObjectNode request = objectMapper.createObjectNode();
        request.put("param_key", key);
        request.put("name", "Cross-test " + valueType);
        request.put("owner_microservice", "T12_BACKOFFICE");
        request.put("parameter_type", "COURSE");
        request.put("value_type", valueType);
        request.set("default_value", defaultValue);
        request.set("validation_rules", rules);
        return request;
    }

    /** Key for a length case: padded to the requested length when the key is the field under test. */
    private static String lengthKey(String field, int length) {
        return "param_key".equals(field) ? fitted(uniqueKey("it.len."), length) : uniqueKey("it.len.");
    }

    /** A valid INTEGER request in which the given text field has exactly the requested length. */
    private ObjectNode requestWithFieldOfLength(String key, String field, int length) {
        ObjectNode request = drawerPayload(key, "INTEGER", objectMapper.getNodeFactory().numberNode(5),
                objectMapper.nullNode());
        if (!"param_key".equals(field)) {
            request.put(field, "x".repeat(length));
        }
        return request;
    }

    private JsonNode body(MvcResult result) throws IOException {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** Reads a JSONB column as JSON; a SQL NULL reads as a JSON null. */
    private JsonNode storedJson(String sql, String key) throws IOException {
        String stored = jdbcTemplate.queryForObject(sql, String.class, key);
        return stored == null ? objectMapper.nullNode() : objectMapper.readTree(stored);
    }

    /** Compares two JSON values ignoring the order of the object fields but not the number types. */
    private static void assertSameJson(JsonNode expected, JsonNode actual) {
        assertThat(actual.equals(expected)).as("JSON expected %s but was %s", expected, actual).isTrue();
    }

    /** The SQLSTATE of the PostgreSQL error behind a Spring data access exception, or null. */
    private static String sqlStateOf(Throwable thrown) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(thrown);
        return cause instanceof SQLException sqlException ? sqlException.getSQLState() : null;
    }

    private static JsonNode findByKey(JsonNode array, String keyField, String key) {
        for (JsonNode entry : array) {
            if (key.equals(entry.path(keyField).asText())) {
                return entry;
            }
        }
        throw new AssertionError("No entry with " + keyField + "=" + key + " in " + array);
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        Iterator<String> iterator = node.fieldNames();
        iterator.forEachRemaining(names::add);
        return names;
    }

    private int count(String sql, String key) {
        Integer total = jdbcTemplate.queryForObject(sql, Integer.class, key);
        return total == null ? 0 : total;
    }

    private static String uniqueKey(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }

    /** Pads the prefix with letters until it has exactly the requested length. */
    private static String fitted(String prefix, int length) {
        return (prefix + "x".repeat(Math.max(0, length - prefix.length()))).substring(0, length);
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

    private static MockHttpServletRequestBuilder asService(MockHttpServletRequestBuilder builder, String scopes) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", "courses-service")
                .header("X-Service-Scopes", scopes);
    }

    /** Changing a value is an organization operation: the Gateway forwards the organization of the caller. */
    private static MockHttpServletRequestBuilder asAdminOfOrganization(MockHttpServletRequestBuilder builder) {
        return asAdmin(builder)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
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
}
