package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.settings.SystemSettingResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationSystemSetting;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.SystemSetting;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationSystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.SystemSettingRepository;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Integration tests of the system settings (HU19, S3-10) against a real PostgreSQL
 * (Testcontainers). Flyway runs the real migrations, so the V36 seed, the {@code @Version}
 * column and the transactional outbox are exercised as they run in production. Only
 * PostgreSQL is required: the audit event goes through the outbox, not straight to Kafka.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=administration,reporting",
        "spring.flyway.default-schema=administration"
})
class SystemSettingServiceIntegrationTest {

    /**
     * PostgreSQL container shared by all the tests of this class.
     */
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("backoffice_db")
            .withUsername("backoffice")
            .withPassword("backoffice");

    /** Acting admin of the changes. */
    private static final String ADMIN_ID = "admin-it";

    /** Use case port under test. */
    private final SystemSettingService systemSettingService;

    /** Repository used to read and to write a stale copy of a setting. */
    private final SystemSettingRepository systemSettingRepository;

    /** Outbox where the audit event must land in the same transaction. */
    private final OutboxMessageRepository outboxMessageRepository;

    /** Opens the transactions that reproduce two admins saving at once. */
    private final OrganizationSystemSettingRepository organizationSystemSettingRepository;

    /** Reads back the envelope stored in the outbox. */
    private final ObjectMapper objectMapper;

    /**
     * Constructor injection follows the strict injection standard of the
     * project; JUnit needs the {@code @Autowired} for the SpringExtension.
     *
     * @param systemSettingService    use case port under test
     * @param systemSettingRepository repository of the settings
     * @param outboxMessageRepository repository of the transactional outbox
     * @param transactionManager      transaction manager of the application
     * @param objectMapper            JSON mapper of the application
     */
    @Autowired
    SystemSettingServiceIntegrationTest(SystemSettingService systemSettingService,
                                        SystemSettingRepository systemSettingRepository,
                                        OutboxMessageRepository outboxMessageRepository,
                                        OrganizationSystemSettingRepository organizationSystemSettingRepository,
                                        ObjectMapper objectMapper) {
        this.systemSettingService = systemSettingService;
        this.systemSettingRepository = systemSettingRepository;
        this.outboxMessageRepository = outboxMessageRepository;
        this.organizationSystemSettingRepository = organizationSystemSettingRepository;
        this.objectMapper = objectMapper;
    }

    @BeforeEach
    void setOrganizationContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER,
                TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearOrganizationContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("update stores the organization override with the next version and writes its audit event to the outbox")
    void update_newValue_bumpsVersionAndWritesOutbox() {
        // GIVEN
        int sharedVersion = systemSettingRepository.findById("SYS-01").orElseThrow().getVersion();
        long outboxBefore = outboxMessageRepository.count();

        // WHEN
        SystemSettingResponseDto result = systemSettingService.update("SYS-01", "en", ADMIN_ID);

        // THEN the first override follows the shared version and the shared row is left alone
        OrganizationSystemSetting override = overrideOf("SYS-01");
        assertThat(result.getVersion()).isEqualTo(sharedVersion + 1);
        assertThat(override.getVersion()).isEqualTo(sharedVersion + 1);
        assertThat(override.getValue()).isEqualTo("en");
        assertThat(override.getUpdatedBy()).isEqualTo(ADMIN_ID);
        SystemSetting shared = systemSettingRepository.findById("SYS-01").orElseThrow();
        assertThat(shared.getVersion()).isEqualTo(sharedVersion);
        assertThat(shared.getValue()).isNotEqualTo("en");
        assertThat(outboxMessageRepository.count()).isEqualTo(outboxBefore + 1);
    }

    @Test
    @DisplayName("a repeated value creates no new version and no new audit event")
    void update_sameValue_keepsTheVersionAndAuditsOnce() {
        // GIVEN a value already saved by the organization
        systemSettingService.update("SYS-02", "America/Argentina/Buenos_Aires", ADMIN_ID);
        int versionAfterFirst = overrideOf("SYS-02").getVersion();

        // WHEN the same value is saved again
        systemSettingService.update("SYS-02", "America/Argentina/Buenos_Aires", ADMIN_ID);

        // THEN
        assertThat(overrideOf("SYS-02").getVersion()).isEqualTo(versionAfterFirst);
        assertThat(outboxRowsOf("SYS-02")).hasSize(1);
    }

    @Test
    @DisplayName("two successive saves of the same organization stack their versions and each one is audited")
    void update_successiveSaves_stackVersionsAndAuditEachOne() {
        // GIVEN a first save of SYS-03
        systemSettingService.update("SYS-03", "yyyy-MM-dd HH:mm", ADMIN_ID);
        int versionAfterFirst = overrideOf("SYS-03").getVersion();

        // WHEN a second admin saves a different value
        systemSettingService.update("SYS-03", "dd-MM-yyyy HH:mm", ADMIN_ID);

        // THEN the row lock serializes them: the last value wins with the next version and both are audited
        OrganizationSystemSetting override = overrideOf("SYS-03");
        assertThat(override.getValue()).isEqualTo("dd-MM-yyyy HH:mm");
        assertThat(override.getVersion()).isEqualTo(versionAfterFirst + 1);
        assertThat(outboxRowsOf("SYS-03")).hasSize(2);
    }

    @Test
    @DisplayName("update writes an audit event with the action, the key, both snapshots and the actor")
    void update_newValue_writesAuditPayload() throws JsonProcessingException {
        // WHEN
        systemSettingService.update("SYS-04", "en-US", ADMIN_ID);

        // THEN
        List<OutboxMessage> rows = outboxRowsOf("SYS-04");
        assertThat(rows).hasSize(1);
        OutboxMessage row = rows.get(0);
        assertThat(row.getEventType()).isEqualTo("SYSTEM_SETTING_CHANGED");
        assertThat(row.getParamKey()).isEqualTo(ADMIN_ID);
        JsonNode payload = objectMapper.readTree(row.getPayload()).get("payload");
        assertThat(payload.get("action").asText()).isEqualTo("SYSTEM_SETTING_CHANGED");
        assertThat(payload.get("target").asText()).isEqualTo("SystemSetting");
        assertThat(payload.get("target_key").asText()).isEqualTo("SYS-04");
        assertThat(payload.get("old_value").get("value").asText()).isEqualTo("es-AR");
        assertThat(payload.get("new_value").get("value").asText()).isEqualTo("en-US");
        assertThat(payload.get("actor_id").asText()).isEqualTo(ADMIN_ID);
        assertThat(payload.get("actor_role").asText()).isEqualTo("ADMIN");
    }

    private OrganizationSystemSetting overrideOf(String key) {
        return organizationSystemSettingRepository
                .findByOrganizationIdAndSettingKey(TestOrganizations.ORGANIZATION_ID, key).orElseThrow();
    }

    /**
     * Outbox rows of one setting; each test changes a different key, so they do not mix.
     *
     * @param key setting key
     * @return the rows whose aggregate is that setting
     */
    private List<OutboxMessage> outboxRowsOf(String key) {
        return outboxMessageRepository.findAll().stream()
                .filter(row -> key.equals(row.getAggregateId()))
                .toList();
    }
}
