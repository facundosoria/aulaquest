package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.services.OutboxPublisherService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Luciano's S3-04 (BE #201) against a real PostgreSQL migrated by Flyway and a
 * real Kafka broker. A definition is created through the real HTTP endpoint and the Spring
 * Security chain, and the test checks what the unit tests cannot see with mocks: the
 * PARAMETER_DEFINITION_CREATED row written in the same transaction (and rolled back with it),
 * its snake_case envelope against the contract fixture, its trip to administration.events keyed
 * by param_key, and the parameter_type that a later value change carries in
 * GLOBAL_CONFIGURATION_CHANGED.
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
@DisplayName("S3-04 parameter definition events end to end (cross-testing Luciano)")
class ParameterDefinitionEventIntegrationTest {

    /** Real PostgreSQL, same image as the project compose. */
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("backoffice_db")
            .withUsername("backoffice")
            .withPassword("backoffice");

    /** Real Kafka broker, same image as the project compose. */
    @Container
    static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"));

    private static final String BASE_URL = "/api/backoffice/parameters";
    private static final String TOPIC = "administration.events";
    private static final String DEFINITION_CREATED = "PARAMETER_DEFINITION_CREATED";
    private static final String CONFIGURATION_CHANGED = "GLOBAL_CONFIGURATION_CHANGED";
    private static final String PRODUCER = "tema-12-backoffice-service";
    private static final String FIXTURE = "fixtures/parameter-definition-created-domain-event.json";
    private static final String ADMIN_ID = "6f1d2a9e-3b4c-5d6e-8f70-a1b2c3d4e5f6";
    private static final String REQUEST_ID = "req-s304-it";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";
    private static final long POLL_TIMEOUT_MS = 20000L;
    private static final long RACE_TIMEOUT_SECONDS = 30L;

    private static final String OUTBOX_ROWS_SQL = "SELECT aggregate_type, aggregate_id, param_key, event_type,"
            + " payload, status, request_id, traceparent, topic FROM administration.outbox_message"
            + " WHERE aggregate_id = ? AND event_type = ? ORDER BY created_at";
    private static final String COUNT_DEFINITION_SQL =
            "SELECT count(*) FROM administration.parameter_definition WHERE param_key = ?";
    private static final String COUNT_GLOBAL_SQL =
            "SELECT count(*) FROM administration.global_parameter WHERE param_key = ?";
    private static final String COUNT_HISTORY_SQL =
            "SELECT count(*) FROM administration.global_parameter_history WHERE param_key = ?";

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final OutboxPublisherService outboxPublisherService;

    private MockMvc mockMvc;

    ParameterDefinitionEventIntegrationTest(WebApplicationContext webApplicationContext,
                                            JdbcTemplate jdbcTemplate,
                                            ObjectMapper objectMapper,
                                            OutboxPublisherService outboxPublisherService) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.outboxPublisherService = outboxPublisherService;
    }

    /**
     * Points the producer at the Kafka container and keeps the outbox scheduler idle,
     * so only the explicit publication cycle of the test sends rows.
     *
     * @param registry dynamic test properties
     */
    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("outbox.publisher.topic", () -> TOPIC);
        registry.add("outbox.publisher.initial-delay-ms", () -> "3600000");
        registry.add("outbox.publisher.fixed-delay-ms", () -> "3600000");
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("POST /parameters as ADMIN stores definition, global value, history and one outbox event")
    void createDefinition_asAdmin_persistsDefinitionAndOneOutboxEventKeyedByParamKey() throws Exception {
        // GIVEN a new definition built from the contract fixture
        String key = uniqueKey("it.create.");
        String body = definitionRequest(key).toString();

        // WHEN
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(body));

        // THEN the definition answers 201 in snake_case
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.param_key").value(key))
                .andExpect(jsonPath("$.parameter_type").value("COURSE"))
                .andExpect(jsonPath("$.value_type").value("INTEGER"))
                .andExpect(jsonPath("$.default_value").value(250))
                .andExpect(jsonPath("$.created_by").value(ADMIN_ID));

        // THEN the definition, its global value (version 1) and its history are stored together
        assertThat(count(COUNT_DEFINITION_SQL, key)).isEqualTo(1);
        Map<String, Object> global = jdbcTemplate.queryForMap(
                "SELECT version, parameter_type, value::text AS value FROM administration.global_parameter"
                        + " WHERE param_key = ?", key);
        assertThat(global).containsEntry("version", 1).containsEntry("parameter_type", "COURSE")
                .containsEntry("value", "250");
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);

        // THEN exactly one PENDING outbox row, partitioned by the param_key, with the request trace
        List<Map<String, Object>> rows = outboxRows(key, DEFINITION_CREATED);
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.get(0);
        assertThat(row).containsEntry("aggregate_type", "ParameterDefinition")
                .containsEntry("param_key", key)
                .containsEntry("status", "PENDING")
                .containsEntry("request_id", REQUEST_ID)
                .containsEntry("traceparent", TRACEPARENT);
        assertThat(row.get("topic")).isNull();
    }

    @Test
    @DisplayName("The stored PARAMETER_DEFINITION_CREATED envelope has the exact shape of the contract fixture")
    void createDefinition_storedEnvelope_matchesContractFixture() throws Exception {
        // GIVEN the contract fixture and a request with the same payload values
        JsonNode fixture = readFixture();
        String key = uniqueKey("it.fixture.");
        String body = definitionRequest(key).toString();

        // WHEN
        mockMvc.perform(asAdmin(post(BASE_URL)).content(body)).andExpect(status().isCreated());

        // THEN the envelope and payload carry exactly the fixture field names (snake_case)
        JsonNode envelope = objectMapper.readTree((String) outboxRows(key, DEFINITION_CREATED).get(0).get("payload"));
        assertThat(fieldNames(envelope)).isEqualTo(fieldNames(fixture));
        assertThat(fieldNames(envelope.get("payload"))).isEqualTo(fieldNames(fixture.get("payload")));

        // THEN the envelope values follow the contract
        assertThat(envelope.get("event_type").asText()).isEqualTo(DEFINITION_CREATED);
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("producer").asText()).isEqualTo(fixture.get("producer").asText()).isEqualTo(PRODUCER);
        assertThat(UUID.fromString(envelope.get("event_id").asText())).isNotNull();

        // THEN the payload repeats the fixture values, with the generated key and actor
        JsonNode payload = envelope.get("payload");
        JsonNode expected = fixture.get("payload");
        assertThat(payload.get("param_key").asText()).isEqualTo(key);
        for (String field : List.of("name", "description", "owner_microservice", "parameter_type", "value_type",
                "validation_rules", "default_value", "status", "version")) {
            assertThat(payload.get(field)).as(field).isEqualTo(expected.get(field));
        }
        assertThat(payload.get("created_by").asText()).isEqualTo(ADMIN_ID);
        assertThat(payload.get("created_at").asText()).matches(ISO_UTC_SECONDS);
    }

    @Test
    @DisplayName("The outbox publisher sends the definition event to administration.events keyed by param_key")
    void createDefinition_publicationCycle_reachesKafkaKeyedByParamKeyWithTraceHeaders() throws Exception {
        // GIVEN a definition created through the endpoint
        String key = uniqueKey("it.kafka.");
        mockMvc.perform(asAdmin(post(BASE_URL)).content(definitionRequest(key).toString()))
                .andExpect(status().isCreated());
        String storedPayload = (String) outboxRows(key, DEFINITION_CREATED).get(0).get("payload");

        // WHEN the outbox publication cycle runs
        outboxPublisherService.publishPendingMessages();

        // THEN the broker holds the envelope unchanged, keyed by param_key and with the trace headers
        ConsumerRecord<String, String> published = consumeByKey(key);
        assertThat(published.value()).isEqualTo(storedPayload);
        assertThat(headerValue(published, "X-Request-Id")).isEqualTo(REQUEST_ID);
        assertThat(headerValue(published, "traceparent")).isEqualTo(TRACEPARENT);
        assertThat(outboxRows(key, DEFINITION_CREATED).get(0)).containsEntry("status", "PUBLISHED");
    }

    @Test
    @DisplayName("A duplicate definition answers 409 and does not add a second event")
    void createDefinition_duplicateKey_returns409WithoutSecondEvent() throws Exception {
        // GIVEN a definition already created
        String key = uniqueKey("it.dup.");
        String body = definitionRequest(key).toString();
        mockMvc.perform(asAdmin(post(BASE_URL)).content(body)).andExpect(status().isCreated());

        // WHEN the same key is created again
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(body));

        // THEN
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Parameter definition already exists: " + key))
                .andExpect(jsonPath("$.timestamp").exists());
        assertThat(outboxRows(key, DEFINITION_CREATED)).hasSize(1);
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);
    }

    @Test
    @DisplayName("A definition for a key seeded by Flyway (PAR-13) answers 409 without event")
    void createDefinition_seededParameterKey_returns409WithoutEvent() throws Exception {
        // GIVEN PAR-13, seeded as global parameter and definition by the migrations
        String body = definitionRequest("PAR-13").toString();

        // WHEN
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(body));

        // THEN
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Parameter definition already exists: PAR-13"));
        assertThat(outboxRows("PAR-13", DEFINITION_CREATED)).isEmpty();
    }

    @Test
    @DisplayName("A default value outside its own rules answers 400 and leaves no row nor event")
    void createDefinition_defaultValueBreaksRules_returns400AndPersistsNothing() throws Exception {
        // GIVEN a default value above the declared max (500)
        String key = uniqueKey("it.invalid.");
        ObjectNode request = definitionRequest(key);
        request.put("default_value", 900);

        // WHEN
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Value for " + key + " must be an integer between 1 and 500"));
        assertNothingStored(key);
    }

    @Test
    @DisplayName("A request rejected by bean validation (parameter_type) answers 400 and leaves no event")
    void createDefinition_invalidParameterType_returns400AndPersistsNothing() throws Exception {
        // GIVEN an unknown classification
        String key = uniqueKey("it.type.");
        ObjectNode request = definitionRequest(key);
        request.put("parameter_type", "COHORT");

        // WHEN
        ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString()));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("parameter_type must be either COURSE or SYSTEM"));
        assertNothingStored(key);
    }

    @ParameterizedTest(name = "POST as {0} answers 403 and leaves no event")
    @CsvSource({"user,PROFESSOR", "user,STUDENT", "service,'MS,backoffice.parameters.read'"})
    @DisplayName("Only ADMIN creates definitions: other principals get 403 through the real chain")
    void createDefinition_nonAdminPrincipal_returns403AndPersistsNothing(String principalType, String grants)
            throws Exception {
        // GIVEN a principal without the ADMIN role
        String key = uniqueKey("it.forbidden.");
        MockHttpServletRequestBuilder request = "service".equals(principalType)
                ? asService(post(BASE_URL), grants)
                : asUser(post(BASE_URL), grants,
                        UUID.nameUUIDFromBytes(("usr-" + grants.toLowerCase()).getBytes(StandardCharsets.UTF_8)).toString());

        // WHEN
        ResultActions result = mockMvc.perform(request.content(definitionRequest(key).toString()));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied: insufficient permissions"));
        assertNothingStored(key);
    }

    @Test
    @DisplayName("If the outbox insert fails, the definition, global value and history roll back with it")
    void createDefinition_outboxInsertFails_rollsBackTheWholeCreation() throws Exception {
        // GIVEN the database rejects the outbox row of this definition (test-only trigger)
        String key = uniqueKey("it.reject.");
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION administration.it_reject_definition_event() RETURNS trigger AS $$
                BEGIN
                    IF NEW.event_type = 'PARAMETER_DEFINITION_CREATED' AND NEW.aggregate_id LIKE 'it.reject.%' THEN
                        RAISE EXCEPTION 'outbox unavailable (integration test)';
                    END IF;
                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql""");
        jdbcTemplate.execute("CREATE TRIGGER it_reject_definition_event BEFORE INSERT ON administration.outbox_message"
                + " FOR EACH ROW EXECUTE FUNCTION administration.it_reject_definition_event()");

        try {
            // WHEN
            ResultActions result = mockMvc.perform(asAdmin(post(BASE_URL)).content(definitionRequest(key).toString()));

            // THEN the request fails and nothing of the creation survives
            result.andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.message").value("An internal server error occurred"));
            assertNothingStored(key);
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS it_reject_definition_event ON administration.outbox_message");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS administration.it_reject_definition_event()");
        }
    }

    @Test
    @DisplayName("Two concurrent creations of the same key keep one definition and one event")
    void createDefinition_concurrentSameKey_keepsOneDefinitionAndOneEvent() throws Exception {
        // GIVEN two ADMIN requests racing for the same new key
        String key = uniqueKey("it.race.");

        // WHEN
        List<Integer> statuses = raceTwoCreations(key);

        // THEN exactly one wins and the loser leaves nothing behind
        assertThat(statuses).containsOnlyOnce(201);
        assertThat(count(COUNT_DEFINITION_SQL, key)).isEqualTo(1);
        assertThat(count(COUNT_GLOBAL_SQL, key)).isEqualTo(1);
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);
        assertThat(outboxRows(key, DEFINITION_CREATED)).hasSize(1);
    }

    @Test
    @DisplayName("The loser of a concurrent creation of the same key answers 409, as documented")
    void createDefinition_concurrentSameKey_loserReturns409() throws Exception {
        // GIVEN two ADMIN requests racing for the same new key
        String key = uniqueKey("it.race.");

        // WHEN
        List<Integer> statuses = raceTwoCreations(key);

        // THEN
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    }

    @Test
    @DisplayName("A value change of a created COURSE definition publishes GLOBAL_CONFIGURATION_CHANGED with parameter_type")
    void updateValue_afterDefinitionCreated_appendsConfigurationChangedWithParameterType() throws Exception {
        // GIVEN a COURSE definition created through the endpoint (version 1, default 250)
        String key = uniqueKey("it.change.");
        mockMvc.perform(asAdmin(post(BASE_URL)).content(definitionRequest(key).toString()))
                .andExpect(status().isCreated());
        ownInOrganization(key);

        // WHEN an ADMIN changes the value of its organization
        ResultActions result = mockMvc.perform(asAdminOfOrganization(put(BASE_URL + "/" + key))
                .header("Idempotency-Key", "idem-" + UUID.randomUUID())
                .content("{\"value\": 300, \"reason\": \"Cross-testing S3-04\"}"));

        // THEN the change answers version 2
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.parameter_type").value("COURSE"));

        // THEN one change event shares the partition key of the definition event
        List<Map<String, Object>> rows = outboxRows(key, CONFIGURATION_CHANGED);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("aggregate_type", "GlobalParameter").containsEntry("param_key", key);
        assertThat(outboxRows(key, DEFINITION_CREATED).get(0)).containsEntry("param_key", key);

        // THEN the envelope carries the contract fields, including parameter_type
        JsonNode envelope = objectMapper.readTree((String) rows.get(0).get("payload"));
        assertThat(envelope.get("producer").asText()).isEqualTo(PRODUCER);
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        JsonNode payload = envelope.get("payload");
        assertThat(fieldNames(payload)).isEqualTo(Set.of("param_key", "value", "version", "parameter_type",
                "old_value", "new_value", "changed_by", "changed_at"));
        assertThat(payload.get("param_key").asText()).isEqualTo(key);
        assertThat(payload.get("parameter_type").asText()).isEqualTo("COURSE");
        assertThat(payload.get("value").asInt()).isEqualTo(300);
        assertThat(payload.get("version").asInt()).isEqualTo(2);
        assertThat(payload.get("old_value").asText()).isEqualTo("250");
        assertThat(payload.get("new_value").asText()).isEqualTo("300");
        assertThat(payload.get("changed_by").asText()).isEqualTo(ADMIN_ID);
    }

    @ParameterizedTest(name = "PUT {0} publishes parameter_type {1}")
    @CsvSource({"PAR-13,COURSE", "PAR-16,SYSTEM"})
    @DisplayName("Seeded parameters publish the parameter_type classified by the V35 migration")
    void updateValue_seededParameter_publishesMigratedParameterType(String key, String expectedType)
            throws Exception {
        // GIVEN a seeded parameter and the change events it already has
        int previousEvents = outboxRows(key, CONFIGURATION_CHANGED).size();

        // WHEN an ADMIN changes its value
        mockMvc.perform(asAdminOfOrganization(put(BASE_URL + "/" + key))
                        .header("Idempotency-Key", "idem-" + UUID.randomUUID())
                        .content("{\"value\": " + (previousEvents + 7) + ", \"reason\": \"Cross-testing S3-04\"}"))
                .andExpect(status().isOk());

        // THEN the new event carries the classification of the migration
        List<Map<String, Object>> rows = outboxRows(key, CONFIGURATION_CHANGED);
        assertThat(rows).hasSize(previousEvents + 1);
        JsonNode payload = objectMapper.readTree((String) rows.get(rows.size() - 1).get("payload")).get("payload");
        assertThat(payload.get("parameter_type").asText()).isEqualTo(expectedType);
    }

    @Test
    @DisplayName("A created COURSE definition is served to Courses by course-defaults and validate (S3-05)")
    void createDefinition_courseType_isServedByCourseDefaultsAndValidate() throws Exception {
        // GIVEN a COURSE definition created through the endpoint (rules 1..500)
        String key = uniqueKey("it.course.");
        mockMvc.perform(asAdmin(post(BASE_URL)).content(definitionRequest(key).toString()))
                .andExpect(status().isCreated());

        // WHEN Courses reads the default and validates an override
        ResultActions defaults = mockMvc.perform(asService(get(BASE_URL + "/course-defaults/" + key),
                "MS,backoffice.parameters.read"));
        ResultActions validation = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/" + key + "/validate"),
                "MS,backoffice.parameters.read").content("{\"value\": 600}"));

        // THEN both see the new definition with its rules and version 1
        defaults.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value(key))
                .andExpect(jsonPath("$.value").value(250))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.parameter_type").value("COURSE"))
                .andExpect(jsonPath("$.constraints.min").value(1))
                .andExpect(jsonPath("$.constraints.max").value(500));
        validation.andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("OUT_OF_RANGE"))
                .andExpect(jsonPath("$.global_version").value(1));
    }

    @Test
    @DisplayName("A created SYSTEM definition stays out of course-defaults and cannot be validated as override")
    void createDefinition_systemType_isNotServedToCourses() throws Exception {
        // GIVEN a SYSTEM definition created through the endpoint
        String key = uniqueKey("it.system.");
        ObjectNode request = definitionRequest(key);
        request.put("parameter_type", "SYSTEM");
        mockMvc.perform(asAdmin(post(BASE_URL)).content(request.toString())).andExpect(status().isCreated());

        // WHEN Courses asks for it
        ResultActions single = mockMvc.perform(asService(get(BASE_URL + "/course-defaults/" + key),
                "MS,backoffice.parameters.read"));
        ResultActions validation = mockMvc.perform(asServiceOfOrganization(post(BASE_URL + "/" + key + "/validate"),
                "MS,backoffice.parameters.read").content("{\"value\": 10}"));
        MvcResult all = mockMvc.perform(asService(get(BASE_URL + "/course-defaults"),
                "MS,backoffice.parameters.read")).andExpect(status().isOk()).andReturn();

        // THEN it is a 404 for Courses and the event still announces it as SYSTEM
        single.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Parameter not found with key: " + key));
        validation.andExpect(status().isNotFound());
        assertThat(objectMapper.readTree(all.getResponse().getContentAsString()).findValuesAsText("key"))
                .doesNotContain(key);
        JsonNode payload = objectMapper.readTree((String) outboxRows(key, DEFINITION_CREATED).get(0).get("payload"))
                .get("payload");
        assertThat(payload.get("parameter_type").asText()).isEqualTo("SYSTEM");
    }

    private List<Integer> raceTwoCreations(String key) throws Exception {
        // A test-only trigger widens the window between the existence check and the insert,
        // so both requests pass the check before either one commits.
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION administration.it_slow_definition_insert() RETURNS trigger AS $$
                BEGIN
                    IF NEW.param_key LIKE 'it.race.%' THEN
                        PERFORM pg_sleep(1);
                    END IF;
                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql""");
        jdbcTemplate.execute("CREATE TRIGGER it_slow_definition_insert BEFORE INSERT"
                + " ON administration.parameter_definition"
                + " FOR EACH ROW EXECUTE FUNCTION administration.it_slow_definition_insert()");
        // One request first, alone: it fills the annotation caches of the controller. Two cold
        // requests filling them at once can deadlock inside Spring's ConcurrentReferenceHashMap
        // (nested computeIfAbsent in AnnotationTypeMappings), which hung the whole build.
        mockMvc.perform(asAdmin(get(BASE_URL + "/capabilities"))).andReturn();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            String body = definitionRequest(key).toString();
            CountDownLatch start = new CountDownLatch(1);
            Callable<Integer> creation = () -> {
                start.await();
                MvcResult result = mockMvc.perform(asAdmin(post(BASE_URL)).content(body)).andReturn();
                return result.getResponse().getStatus();
            };
            Future<Integer> first = executor.submit(creation);
            Future<Integer> second = executor.submit(creation);
            start.countDown();
            return List.of(first.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    second.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS it_slow_definition_insert"
                    + " ON administration.parameter_definition");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS administration.it_slow_definition_insert()");
        }
    }

    private void assertNothingStored(String key) {
        assertThat(count(COUNT_DEFINITION_SQL, key)).isZero();
        assertThat(count(COUNT_GLOBAL_SQL, key)).isZero();
        assertThat(count(COUNT_HISTORY_SQL, key)).isZero();
        assertThat(outboxRows(key, DEFINITION_CREATED)).isEmpty();
    }

    private ObjectNode definitionRequest(String key) throws IOException {
        JsonNode payload = readFixture().get("payload");
        ObjectNode request = objectMapper.createObjectNode();
        request.put("param_key", key);
        for (String field : List.of("name", "description", "owner_microservice", "parameter_type", "value_type",
                "validation_rules", "default_value")) {
            request.set(field, payload.get(field));
        }
        return request;
    }

    private JsonNode readFixture() throws IOException {
        try (InputStream input = new ClassPathResource(FIXTURE).getInputStream()) {
            return objectMapper.readTree(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        Iterator<String> iterator = node.fieldNames();
        iterator.forEachRemaining(names::add);
        return names;
    }

    private List<Map<String, Object>> outboxRows(String aggregateId, String eventType) {
        return jdbcTemplate.queryForList(OUTBOX_ROWS_SQL, aggregateId, eventType);
    }

    private int count(String sql, String key) {
        Integer total = jdbcTemplate.queryForObject(sql, Integer.class, key);
        return total == null ? 0 : total;
    }

    private ConsumerRecord<String, String> consumeByKey(String key) {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "it-s304-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        List<ConsumerRecord<String, String>> matches = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(TOPIC));
            long deadline = System.currentTimeMillis() + POLL_TIMEOUT_MS;
            while (matches.isEmpty() && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> received : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(received.key())) {
                        matches.add(received);
                    }
                }
            }
        }
        assertThat(matches).as("record keyed by " + key).hasSize(1);
        return matches.get(0);
    }

    private static String headerValue(ConsumerRecord<String, String> received, String name) {
        Header header = received.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static String uniqueKey(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }

    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder builder) {
        return asUser(builder, "ADMIN", ADMIN_ID)
                .header("X-Request-Id", REQUEST_ID)
                .header("traceparent", TRACEPARENT);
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

    /** Validation of an override is an organization operation: the Gateway forwards the organization of the caller. */
    private static MockHttpServletRequestBuilder asServiceOfOrganization(MockHttpServletRequestBuilder builder,
                                                                         String scopes) {
        return asService(builder, scopes)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }

    /** Changing a value is an organization operation: the Gateway forwards the organization of the caller. */
    private static MockHttpServletRequestBuilder asAdminOfOrganization(MockHttpServletRequestBuilder builder) {
        return asAdmin(builder)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }
    @MockitoSpyBean
    private ParameterValidationService raceValidation;

    @Test
    @DisplayName("A committed winner between precheck and merge must leave the loser as a conflict")
    void createDefinition_winnerCommitsBeforeMerge_returns409() throws Exception {
        // GIVEN
        String key = uniqueKey("it.merge.");
        AtomicBoolean first = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (key.equals(((ParameterDefinition)
                    invocation.getArgument(0)).getParamKey()) && first.compareAndSet(true, false)) {
                try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
                    Future<Integer> winner = executor.submit(() -> mockMvc.perform(asAdmin(post(BASE_URL))
                            .content(definitionRequest(key).put("name", "Winner").toString())).andReturn().getResponse().getStatus());
                    assertThat(winner.get(30, TimeUnit.SECONDS)).isEqualTo(201);
                }
            }
            return invocation.callRealMethod();
        }).when(raceValidation).validateOrThrow(any(ParameterDefinition.class), any());
        // WHEN
        int loser = mockMvc.perform(asAdmin(post(BASE_URL)).content(definitionRequest(key).put("name", "Loser").toString()))
                .andReturn().getResponse().getStatus();
        // THEN
        assertThat(loser).isEqualTo(409);
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM administration.parameter_definition WHERE param_key = ?",
                String.class, key)).isEqualTo("Winner");
        assertThat(count(COUNT_HISTORY_SQL, key)).isEqualTo(1);
        assertThat(outboxRows(key, DEFINITION_CREATED)).hasSize(1);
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
