package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.reporting.consumers.KafkaOrganizationResolver;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import testsupport.SecuredTestController;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sends requests through the real security chain and the MVC interceptor to PostgreSQL to check that only
 * an authorized person carrying the organization header leaves an attested organization behind, and that the
 * Kafka resolver then accepts its events. Every test uses its own random organization because the service
 * cache lives in the Spring context shared by the tests.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
@Import(SecuredTestController.class)
@DisplayName("Integration tests for the Gateway-attested organization registration")
class OrganizationAttestationIntegrationTest {

    private static final String COUNT_BY_ID_SQL =
            "SELECT count(*) FROM reporting.organization_status WHERE organization_id = ?";
    private static final String COUNT_ALL_SQL = "SELECT count(*) FROM reporting.organization_status";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final KafkaOrganizationResolver kafkaOrganizationResolver;
    private final UUID organizationId = UUID.randomUUID();
    private MockMvc mockMvc;

    OrganizationAttestationIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate,
                                           KafkaOrganizationResolver kafkaOrganizationResolver) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.kafkaOrganizationResolver = kafkaOrganizationResolver;
    }

    private static EventEnvelope<Void> eventOf(UUID eventOrganization) {
        return new EventEnvelope<>(UUID.randomUUID(), "COURSE_CREATED", 1, Instant.now(), "courses-service",
                eventOrganization, null);
    }

    private static ConsumerRecord<String, String> recordOnCourses() {
        return new ConsumerRecord<>("courses.events", 0, 0L, "key", "value");
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
    }

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @AfterEach
    void removeAttestedRow() {
        jdbcTemplate.update("DELETE FROM reporting.organization_status WHERE organization_id = ?", organizationId);
    }

    @Test
    @DisplayName("A person request with a new organization creates an ACTIVE row with the epoch timestamp")
    void get_personWithOrganization_createsActiveRow() throws Exception {
        // GIVEN / WHEN
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN")
                        .header("X-Organization-Id", organizationId.toString()))
                .andExpect(status().isOk());

        // THEN
        String storedStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM reporting.organization_status WHERE organization_id = ?", String.class,
                organizationId);
        Timestamp storedAt = jdbcTemplate.queryForObject(
                "SELECT event_timestamp FROM reporting.organization_status WHERE organization_id = ?",
                Timestamp.class, organizationId);
        assertEquals("ACTIVE", storedStatus);
        assertEquals(Instant.EPOCH, storedAt.toInstant());
    }

    @Test
    @DisplayName("A service principal request never creates an organization row")
    void get_servicePrincipal_doesNotCreateRow() throws Exception {
        // GIVEN / WHEN
        mockMvc.perform(get(SecuredTestController.SERVICE_SCOPE_PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "MS,READ_PARAMS")
                        .header("X-Organization-Id", organizationId.toString()))
                .andExpect(status().isOk());

        // THEN
        assertEquals(0, jdbcTemplate.queryForObject(COUNT_BY_ID_SQL, Integer.class, organizationId));
    }

    @Test
    @DisplayName("A person request without the organization header creates no row")
    void get_personWithoutOrganizationHeader_doesNotCreateRow() throws Exception {
        // GIVEN
        Integer before = jdbcTemplate.queryForObject(COUNT_ALL_SQL, Integer.class);

        // WHEN
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk());

        // THEN
        assertEquals(before, jdbcTemplate.queryForObject(COUNT_ALL_SQL, Integer.class));
    }

    @Test
    @DisplayName("A request without identity is rejected with 401 and creates no row")
    void get_withoutIdentity_returns401AndDoesNotCreateRow() throws Exception {
        // GIVEN / WHEN
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Organization-Id", organizationId.toString()))
                .andExpect(status().isUnauthorized());

        // THEN
        assertEquals(0, jdbcTemplate.queryForObject(COUNT_BY_ID_SQL, Integer.class, organizationId));
    }

    @Test
    @DisplayName("A person denied with 403 by @PreAuthorize creates no organization row")
    void get_personForbiddenByPreAuthorize_returns403AndDoesNotCreateRow() throws Exception {
        // GIVEN / WHEN
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "STUDENT")
                        .header("X-Organization-Id", organizationId.toString()))
                .andExpect(status().isForbidden());

        // THEN
        assertEquals(0, jdbcTemplate.queryForObject(COUNT_BY_ID_SQL, Integer.class, organizationId));
    }

    @Test
    @DisplayName("A malformed organization header keeps the request outcome and creates no row")
    void get_personWithMalformedOrganization_keepsOutcomeAndDoesNotCreateRow() throws Exception {
        // GIVEN
        Integer before = jdbcTemplate.queryForObject(COUNT_ALL_SQL, Integer.class);

        // WHEN
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN")
                        .header("X-Organization-Id", "not-a-uuid"))
                .andExpect(status().isOk());

        // THEN
        assertEquals(before, jdbcTemplate.queryForObject(COUNT_ALL_SQL, Integer.class));
    }

    @Test
    @DisplayName("Before any person request the Kafka resolver rejects the events of the organization")
    void resolve_beforeAttestation_rejectsEvent() {
        // GIVEN
        EventEnvelope<Void> event = eventOf(organizationId);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class,
                () -> kafkaOrganizationResolver.resolve(event, recordOnCourses()));
    }

    @Test
    @DisplayName("After a person request attests the organization, the Kafka resolver accepts its events")
    void resolve_afterAttestation_acceptsEvent() throws Exception {
        // GIVEN
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN")
                        .header("X-Organization-Id", organizationId.toString()))
                .andExpect(status().isOk());

        // WHEN
        UUID resolved = kafkaOrganizationResolver.resolve(eventOf(organizationId), recordOnCourses());

        // THEN
        assertEquals(organizationId, resolved);
    }
}
