package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Luciano's S3-05 (BE #202) against a real PostgreSQL migrated by Flyway.
 * The course parameter contract for Courses (T02, acuerdo-integracion-t02-cursos-parametros.md
 * section 9) is exercised through the real HTTP endpoints and the Spring Security chain with
 * the Gateway header filter: the COURSE catalog seeded by V35, the SYSTEM keys answered as 404,
 * the validation codes of the real strategies and the guarantee that validate persists nothing.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"
})
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=administration,reporting",
        "spring.flyway.default-schema=administration"
})
@TestConstructor(autowireMode = AutowireMode.ALL)
@DisplayName("S3-05 course parameter endpoints on PostgreSQL (cross-testing Luciano)")
class CourseParameterEndpointsIntegrationTest {

    /** Real PostgreSQL, same image as the project compose. */
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("backoffice_db")
            .withUsername("backoffice")
            .withPassword("backoffice");

    private static final String BASE_URL = "/api/backoffice/parameters";
    private static final String DEFAULTS_URL = BASE_URL + "/course-defaults";
    private static final String READ_SCOPE = "MS,backoffice.parameters.read";
    private static final String FORBIDDEN_MESSAGE = "Access denied: insufficient permissions";

    /** COURSE parameters classified by V35, in the param_key order the endpoint uses. */
    private static final List<String> SEEDED_COURSE_KEYS = List.of("PAR-01", "PAR-02", "PAR-03", "PAR-04",
            "PAR-05", "PAR-08", "PAR-09", "PAR-12", "PAR-13", "PAR-19", "PAR-20");

    /** Wire fields of section 9.2: the ParameterResponseDto fields plus parameter_type and constraints. */
    private static final Set<String> COURSE_DEFAULT_FIELDS = Set.of("key", "name", "description", "value",
            "version", "status", "value_type", "consumers", "parameter_type", "constraints", "updated_at",
            "owner_microservice", "origin", "readiness", "dynamic", "drift", "lifecycle_status",
            "organization_id", "scope");

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    private MockMvc mockMvc;

    CourseParameterEndpointsIntegrationTest(WebApplicationContext webApplicationContext,
                                            JdbcTemplate jdbcTemplate,
                                            ObjectMapper objectMapper) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("GET /course-defaults returns exactly the eleven COURSE parameters seeded by V35, no SYSTEM one")
    void getCourseDefaults_flywaySeed_returnsOnlyTheSeededCourseParameters() throws Exception {
        // GIVEN the catalog migrated by Flyway (11 COURSE and 13 SYSTEM definitions)
        List<String> systemKeys = jdbcTemplate.queryForList("SELECT param_key FROM administration.parameter_definition"
                + " WHERE parameter_type = 'SYSTEM'", String.class);

        // WHEN
        JsonNode body = readJson(mockMvc.perform(asUser(get(DEFAULTS_URL), "ADMIN")).andExpect(status().isOk()));

        // THEN only the COURSE keys come back, ordered by key, all typed COURSE
        assertThat(body.isArray()).isTrue();
        List<String> keys = body.findValuesAsText("key");
        assertThat(keys).containsExactlyElementsOf(SEEDED_COURSE_KEYS);
        assertThat(keys).doesNotContainAnyElementsOf(systemKeys);
        assertThat(body.findValuesAsText("parameter_type")).hasSize(SEEDED_COURSE_KEYS.size()).containsOnly("COURSE");
    }

    @Test
    @DisplayName("Every course default carries the snake_case fields of the contract and the global version of the DB")
    void getCourseDefaults_eachItem_hasContractFieldsAndCurrentGlobalVersion() throws Exception {
        // GIVEN the global versions stored in PostgreSQL
        Map<String, Integer> versions = globalVersions();

        // WHEN
        JsonNode body = readJson(mockMvc.perform(asUser(get(DEFAULTS_URL), "PROFESSOR")).andExpect(status().isOk()));

        // THEN each item has exactly the wire fields of section 9.2 and the version of global_parameter
        for (JsonNode item : body) {
            String key = item.get("key").asText();
            assertThat(fieldNames(item)).as(key).isEqualTo(COURSE_DEFAULT_FIELDS);
            assertThat(item.get("version").asInt()).as(key).isEqualTo(versions.get(key));
            assertThat(item.get("updated_at").isTextual()).as(key).isTrue();
            assertThat(item.get("consumers").isArray()).as(key).isTrue();
        }
    }

    @Test
    @DisplayName("constraints are the validation_rules stored in parameter_definition, as they are")
    void getCourseDefaults_constraints_matchStoredValidationRules() throws Exception {
        // GIVEN the validation rules stored by V35
        Map<String, JsonNode> storedRules = storedValidationRules();

        // WHEN
        JsonNode body = readJson(mockMvc.perform(asUser(get(DEFAULTS_URL), "ADMIN")).andExpect(status().isOk()));

        // THEN constraints repeats them for every key, e.g. min/max for scalars and type/rule for objects
        for (JsonNode item : body) {
            String key = item.get("key").asText();
            assertThat(item.get("constraints")).as(key).isEqualTo(storedRules.get(key));
        }
        JsonNode lives = item(body, "PAR-12");
        assertThat(lives.get("constraints").get("rule").asText()).isEqualTo("lives");
        assertThat(item(body, "PAR-20").get("constraints").get("max").asInt()).isEqualTo(168);
    }

    @Test
    @DisplayName("GET /course-defaults/PAR-12 returns the migrated snake_case value with version 2 (V31)")
    void getCourseDefault_par12_returnsMigratedValueAndVersion() throws Exception {
        // GIVEN PAR-12 seeded by V24 and renamed to snake_case keys by V31

        // WHEN
        ResultActions result = mockMvc.perform(asService(get(DEFAULTS_URL + "/PAR-12"), READ_SCOPE));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("PAR-12"))
                .andExpect(jsonPath("$.value.initial_lives").value(3))
                .andExpect(jsonPath("$.value.max_lives").value(3))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.value_type").value("OBJECT"))
                .andExpect(jsonPath("$.parameter_type").value("COURSE"))
                .andExpect(jsonPath("$.constraints.type").value("object"))
                .andExpect(jsonPath("$.constraints.rule").value("lives"));
    }

    @ParameterizedTest(name = "GET /course-defaults/{0} answers 404")
    @ValueSource(strings = {"PAR-16", "PAR-26", "PAR-14", "PAR-99"})
    @DisplayName("A SYSTEM or unknown key answers 404 with ErrorApi on /course-defaults/{key}")
    void getCourseDefault_systemOrUnknownKey_returns404ErrorApi(String key) throws Exception {
        // GIVEN a SYSTEM parameter seeded by V35, or a key that does not exist

        // WHEN
        ResultActions result = mockMvc.perform(asService(get(DEFAULTS_URL + "/" + key), READ_SCOPE));

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Parameter not found with key: " + key));
    }

    @Test
    @DisplayName("The /api/administration alias serves the same course defaults")
    void getCourseDefaults_administrationAlias_returnsSameCatalog() throws Exception {
        // GIVEN the second prefix mapped by the controller

        // WHEN
        JsonNode body = readJson(mockMvc.perform(asUser(get("/api/administration/parameters/course-defaults"),
                "ADMIN")).andExpect(status().isOk()));

        // THEN
        assertThat(body.findValuesAsText("key")).containsExactlyElementsOf(SEEDED_COURSE_KEYS);
    }

    @Test
    @DisplayName("validate with a valid value answers valid=true, no errors and the current global_version")
    void validate_validValue_returnsValidWithCurrentGlobalVersion() throws Exception {
        // GIVEN the current version of PAR-13
        int version = globalVersions().get("PAR-13");

        // WHEN
        ResultActions result = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/PAR-13/validate"), READ_SCOPE)
                .content("{\"value\": 5}"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.errors", empty()))
                .andExpect(jsonPath("$.global_version").value(version));
    }

    @Test
    @DisplayName("validate by a service asserting in the query the organization of the header answers 200")
    void validate_serviceWithMatchingOrganizationQuery_returns200() throws Exception {
        // GIVEN the Gateway forwarded the organization and the caller asserts the same one
        int version = globalVersions().get("PAR-13");

        // WHEN
        ResultActions result = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/PAR-13/validate"), READ_SCOPE)
                .queryParam(OrganizationContext.ORGANIZATION_QUERY_PARAM, TestOrganizations.ORGANIZATION_ID.toString())
                .content("{\"value\": 5}"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.global_version").value(version));
    }

    @Test
    @DisplayName("validate by a service without organization context answers 403 organization-required")
    void validate_serviceWithoutOrganization_returns403() throws Exception {
        // GIVEN a service credential that carries no organization

        // WHEN
        ResultActions result = mockMvc.perform(asService(post(BASE_URL + "/PAR-13/validate"), READ_SCOPE)
                .content("{\"value\": 5}"));

        // THEN there is no fallback to a default organization
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ORGANIZATION_REQUIRED"));
    }

    @ParameterizedTest(name = "validate by a service with organization_id={0} answers 400")
    @ValueSource(strings = {"not-a-uuid", "%20%20"})
    @DisplayName("validate by a service with an invalid or blank organization query answers 400")
    void validate_serviceWithInvalidOrganizationQuery_returns400(String organization) throws Exception {
        // GIVEN a header with the organization and a query that is not a usable assertion
        // WHEN
        ResultActions result = mockMvc.perform(post(BASE_URL + "/PAR-13/validate?organization_id=" + organization)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", "courses-service")
                .header("X-Service-Scopes", READ_SCOPE)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .content("{\"value\": 5}"));

        // THEN
        result.andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("validate by a service whose query contradicts the header answers 403 organization-mismatch")
    void validate_serviceWithContradictingHeader_returns403() throws Exception {
        // GIVEN a header for one organization and a query for another
        // WHEN
        ResultActions result = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/PAR-13/validate"), READ_SCOPE)
                .queryParam(OrganizationContext.ORGANIZATION_QUERY_PARAM, UUID.randomUUID().toString())
                .content("{\"value\": 5}"));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORGANIZATION_MISMATCH"));
    }

    @Test
    @DisplayName("validate by a service with the organization query repeated answers 400")
    void validate_serviceWithRepeatedOrganizationQuery_returns400() throws Exception {
        // GIVEN two organization values
        // WHEN
        ResultActions result = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/PAR-13/validate"), READ_SCOPE)
                .queryParam(OrganizationContext.ORGANIZATION_QUERY_PARAM,
                        TestOrganizations.ORGANIZATION_ID.toString(), UUID.randomUUID().toString())
                .content("{\"value\": 5}"));

        // THEN
        result.andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("validate by a person with only the organization query, without the header, answers 403")
    void validate_personWithOnlyOrganizationQuery_returns403() throws Exception {
        // GIVEN a person: the query is ignored for persons, only the Gateway header counts
        MockHttpServletRequestBuilder builder = post(BASE_URL + "/PAR-13/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes("usr-admin".getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", "ADMIN")
                .queryParam(OrganizationContext.ORGANIZATION_QUERY_PARAM, TestOrganizations.ORGANIZATION_ID.toString())
                .content("{\"value\": 5}");

        // WHEN
        ResultActions result = mockMvc.perform(builder);

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORGANIZATION_REQUIRED"));
    }

    @ParameterizedTest(name = "validate {0} with {1} answers code {2}")
    @CsvSource(delimiter = '|', textBlock = """
            PAR-04 | {"value": 150}                                      | OUT_OF_RANGE
            PAR-20 | {"value": 0}                                        | OUT_OF_RANGE
            PAR-13 | {"value": "5"}                                      | WRONG_TYPE
            PAR-13 | {"value": 2.5}                                      | NOT_WHOLE_NUMBER
            PAR-13 | {}                                                  | EMPTY_VALUE
            PAR-12 | {"value": {"initial_lives": 5, "max_lives": 3}}     | RULE_VIOLATION
            PAR-12 | {"value": {"initial_lives": 3, "max_lives": 11}}    | RULE_VIOLATION
            PAR-01 | {"value": {"easy": 300, "medium": 250, "hard": 500}} | RULE_VIOLATION
            """)
    @DisplayName("validate with an invalid value answers 200, valid=false and the stable code of section 9.3")
    void validate_invalidValue_returnsInvalidWithContractCode(String key, String body, String code) throws Exception {
        // GIVEN the current version of the parameter
        int version = globalVersions().get(key);

        // WHEN
        ResultActions result = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/" + key + "/validate"), READ_SCOPE)
                .content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].field").value("value"))
                .andExpect(jsonPath("$.errors[0].code").value(code))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andExpect(jsonPath("$.global_version").value(version));
    }

    @Test
    @DisplayName("validate out of range names the bounds stored in the definition")
    void validate_outOfRange_messageUsesStoredBounds() throws Exception {
        // GIVEN PAR-04, whose definition allows 0..100

        // WHEN
        ResultActions result = mockMvc.perform(asUser(post(BASE_URL + "/PAR-04/validate"), "PROFESSOR")
                .content("{\"value\": 101}"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.errors[0].message").value(containsString("between 0 and 100")));
    }

    @ParameterizedTest(name = "validate {0} answers 404")
    @ValueSource(strings = {"PAR-16", "PAR-22", "PAR-99"})
    @DisplayName("validate of a SYSTEM or unknown key answers 404 with ErrorApi")
    void validate_systemOrUnknownKey_returns404ErrorApi(String key) throws Exception {
        // GIVEN a SYSTEM parameter that a cohort cannot override, or an unknown key

        // WHEN
        ResultActions result = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/" + key + "/validate"), READ_SCOPE)
                .content("{\"value\": 5}"));

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Parameter not found with key: " + key));
    }

    @Test
    @DisplayName("validate with a malformed body answers 400 with ErrorApi")
    void validate_malformedBody_returns400ErrorApi() throws Exception {
        // GIVEN a body that is not JSON

        // WHEN
        ResultActions result = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/PAR-13/validate"), READ_SCOPE)
                .content("{\"value\": "));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("The request body is missing or malformed"));
    }

    @Test
    @DisplayName("validate persists nothing: value, version, history and outbox stay as they were")
    void validate_validAndInvalidValues_persistNothing() throws Exception {
        // GIVEN the stored state before validating
        Map<String, Object> before = globalRow("PAR-13");
        int historyBefore = countAll("administration.global_parameter_history");
        int outboxBefore = countAll("administration.outbox_message");

        // WHEN a valid and an invalid value are validated, by a service and by a panel user
        mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/PAR-13/validate"), READ_SCOPE).content("{\"value\": 9}"))
                .andExpect(status().isOk());
        mockMvc.perform(asUser(post(BASE_URL + "/PAR-13/validate"), "ADMIN").content("{\"value\": -1}"))
                .andExpect(status().isOk());
        mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/PAR-12/validate"), READ_SCOPE)
                .content("{\"value\": {\"initial_lives\": 10, \"max_lives\": 10}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        // THEN
        assertThat(globalRow("PAR-13")).isEqualTo(before);
        assertThat(countAll("administration.global_parameter_history")).isEqualTo(historyBefore);
        assertThat(countAll("administration.outbox_message")).isEqualTo(outboxBefore);
    }

    @ParameterizedTest(name = "{0} {1} as {2} answers 200")
    @MethodSource("allowedCallers")
    @DisplayName("ADMIN, PROFESSOR and services with the read scope reach the three endpoints")
    void courseEndpoints_allowedCaller_returns200(String method, String path, String caller) throws Exception {
        // GIVEN a caller allowed by the contract

        // WHEN
        ResultActions result = mockMvc.perform(as(caller, request(method, path)));

        // THEN
        result.andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0} {1} as {2} answers 403")
    @MethodSource("forbiddenCallers")
    @DisplayName("Students, gestors and services without role MS plus the read scope get 403 with ErrorApi")
    void courseEndpoints_forbiddenCaller_returns403(String method, String path, String caller) throws Exception {
        // GIVEN a caller outside the contract

        // WHEN
        ResultActions result = mockMvc.perform(as(caller, request(method, path)));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
    }

    @ParameterizedTest(name = "{0} {1} without identity answers 401")
    @MethodSource("endpoints")
    @DisplayName("The three endpoints answer 401 without Gateway identity headers")
    void courseEndpoints_withoutIdentity_returns401(String method, String path) throws Exception {
        // GIVEN no identity headers

        // WHEN
        ResultActions result = mockMvc.perform(request(method, path));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    static Stream<Arguments> endpoints() {
        return Stream.of(
                Arguments.of("GET", DEFAULTS_URL),
                Arguments.of("GET", DEFAULTS_URL + "/PAR-13"),
                Arguments.of("POST", BASE_URL + "/PAR-13/validate"));
    }

    static Stream<Arguments> allowedCallers() {
        return combine(List.of("user:ADMIN", "user:PROFESSOR", "service:" + READ_SCOPE, "service:MS,READ_PARAMS"));
    }

    static Stream<Arguments> forbiddenCallers() {
        return combine(List.of("user:STUDENT", "user:GESTOR", "service:MS", "service:backoffice.parameters.read",
                "service:MS,backoffice.git.organization-repository.read"));
    }

    private static Stream<Arguments> combine(List<String> callers) {
        return endpoints().flatMap(endpoint -> callers.stream()
                .map(caller -> Arguments.of(endpoint.get()[0], endpoint.get()[1], caller)));
    }

    private static MockHttpServletRequestBuilder request(String method, String path) {
        MockHttpServletRequestBuilder builder = "POST".equals(method)
                ? post(path).content("{\"value\": 5}")
                : get(path);
        return builder.contentType(MediaType.APPLICATION_JSON);
    }

    private static MockHttpServletRequestBuilder as(String caller, MockHttpServletRequestBuilder builder) {
        String[] parts = caller.split(":", 2);
        return "service".equals(parts[0]) ? asServiceOfOrganization(builder, parts[1]) : asUser(builder, parts[1]);
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder builder, String role) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase()).getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static MockHttpServletRequestBuilder asService(MockHttpServletRequestBuilder builder, String scopes) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", "courses-service")
                .header("X-Service-Scopes", scopes);
    }

    private JsonNode readJson(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static JsonNode item(JsonNode body, String key) {
        for (JsonNode candidate : body) {
            if (key.equals(candidate.get("key").asText())) {
                return candidate;
            }
        }
        throw new AssertionError("Missing course default " + key);
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private Map<String, Integer> globalVersions() {
        return Map.copyOf(jdbcTemplate.query("SELECT param_key, version FROM administration.global_parameter",
                resultSet -> {
                    Map<String, Integer> versions = new HashMap<>();
                    while (resultSet.next()) {
                        versions.put(resultSet.getString("param_key"), resultSet.getInt("version"));
                    }
                    return versions;
                }));
    }

    private Map<String, JsonNode> storedValidationRules() throws Exception {
        Map<String, JsonNode> rules = new HashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList("SELECT param_key, validation_rules::text AS rules"
                + " FROM administration.parameter_definition")) {
            Object raw = row.get("rules");
            rules.put((String) row.get("param_key"), raw == null ? null : objectMapper.readTree((String) raw));
        }
        return rules;
    }

    private Map<String, Object> globalRow(String key) {
        return jdbcTemplate.queryForMap("SELECT version, value::text AS value, updated_by, updated_at"
                + " FROM administration.global_parameter WHERE param_key = ?", key);
    }

    private int countAll(String table) {
        Integer total = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        return total == null ? 0 : total;
    }

    /** Validation of an override is an organization operation: the Gateway strips the header, so a service sends the query. */
    private static MockHttpServletRequestBuilder asServiceOfOrganization(MockHttpServletRequestBuilder builder,
                                                                         String scopes) {
        return asService(builder, scopes)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }
}
