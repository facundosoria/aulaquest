package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterDefinitionService;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.MDC;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

/** Verifies phase-one audit writes and outbox appends share a transaction. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=administration,reporting",
        "spring.flyway.default-schema=administration",
        "app.audit.topic=identity.audit.events"
})
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
@DisplayName("Parameter and system-setting audit entries on PostgreSQL")
class GlobalParameterAuditEntryIntegrationTest {

    /** Real database using the complete production migration chain. */
    @Container
    @ServiceConnection
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** Existing organization-editable catalogue key. */
    private static final String PARAMETER_KEY = "PAR-13";

    /** Organization-owned definition used for creation and deprecation. */
    private static final String DEFINITION_KEY = "org.audit.transaction";

    /** Supported text setting with a stable seeded default. */
    private static final String SETTING_KEY = "SYS-03";

    /** Human actor shared by the Kafka and local audit contracts. */
    private static final String ACTOR_ID = "audit-admin";

    /** Trusted request correlation populated by the Gateway filter. */
    private static final String REQUEST_ID = "req-audit-transaction";

    /** Historical label of the organization-owned definition. */
    private static final String DEFINITION_NAME = "Organization audit limit";

    /** Seeded parameter value. */
    private static final int ORIGINAL_VALUE = 3;

    /** Valid replacement parameter value. */
    private static final int UPDATED_VALUE = 5;

    /** Outbox appends for an update or a removal. */
    private static final long PARAMETER_OUTBOX_ROWS = 2L;

    /** Creation also emits the definition-created domain event. */
    private static final long DEFINITION_OUTBOX_ROWS = 3L;

    /** Parameter use case with its real transactional proxy. */
    private final GlobalParameterService parameters;

    /** Definition creation use case with its real transactional proxy. */
    private final ParameterDefinitionService definitions;

    /** Setting use case with its real transactional proxy. */
    private final SystemSettingService settings;

    /** Persistence used to inspect and flush audit rows. */
    private final AuditEntryRepository entries;

    /** Direct SQL for outbox assertions and append-only cleanup. */
    private final JdbcTemplate jdbc;

    /** Real recorder; failures are injected after its write, not instead. */
    @MockitoSpyBean
    private AuditRecorder recorder;

    /** Establishes the trusted request and an isolated organization state. */
    @BeforeEach
    void setUp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID_VALUE);
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, REQUEST_ID);
        jdbc.execute("TRUNCATE TABLE administration.organization_parameter, "
                + "administration.organization_parameter_history, administration.organization_parameter_definition, "
                + "administration.organization_system_setting");
        clearAuditAndOutbox();
    }

    /** Clears request state even if a database assertion fails. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        MDC.remove(GatewayAuthenticationFilter.MDC_REQUEST_ID);
        clearAuditAndOutbox();
    }

    /** Verifies each action appends one local row beside its Kafka audit.
     * @param action administrative action to exercise
     */
    @ParameterizedTest
    @EnumSource(Action.class)
    @DisplayName("Each phase-one action commits one audit entry and its unchanged outbox events")
    void action_success_commitsAuditAndOutbox(Action action) {
        // GIVEN
        prepare(action);

        // WHEN
        perform(action);

        // THEN
        assertEquals(1L, entries.count());
        AuditEntry entry = entries.findAll().getFirst();
        assertEquals(TestOrganizations.ORGANIZATION_ID, entry.getOrganizationId());
        assertEquals(ACTOR_ID, entry.getActorId());
        assertEquals("ADMIN", entry.getActorRole());
        assertEquals(AuditActorKind.PERSON.name(), entry.getActorKind());
        assertEquals(REQUEST_ID, entry.getCorrelationId());
        assertEquals(action.eventType(), entry.getEventType());
        assertEquals(action.entityType(), entry.getEntityType());
        assertEquals(action.key(), entry.getEntityKey());
        assertEquals(action.label(jdbc), entry.getEntityLabel());
        assertEquals(action.oldValue(), entry.getOldValue());
        if (action == Action.CREATE) {
            assertEquals(DEFINITION_KEY, ((Map<?, ?>) entry.getNewValue()).get("param_key"));
            assertEquals(ORIGINAL_VALUE, ((Map<?, ?>) entry.getNewValue()).get("default_value"));
        } else {
            assertEquals(action.newValue(), entry.getNewValue());
        }
        assertEquals(action.reason(), entry.getReason());
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM administration.outbox_message "
                + "WHERE topic = 'identity.audit.events' AND event_type = ? AND organization_id = ?",
                Long.class, action.eventType(), TestOrganizations.ORGANIZATION_ID));
        assertEquals(action.outboxRows(), countOutbox());
    }

    /** Verifies organization domain initialization records a single SYSTEM audit row. */
    @Test
    @DisplayName("Initializing organization domains records one SYSTEM audit entry without HTTP request")
    void initializeOrganizationDomains_newOrganization_recordsSystemAuditEntry() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        clearAuditAndOutbox();
        UUID organizationId = UUID.randomUUID();

        // WHEN
        parameters.initializeOrganizationDomains(organizationId, List.of("frc.utn.edu.ar"));

        // THEN
        assertEquals(1L, entries.count());
        AuditEntry entry = entries.findAll().getFirst();
        assertEquals(organizationId, entry.getOrganizationId());
        assertEquals(AuditActions.PARAMETER_CHANGED, entry.getEventType());
        assertEquals(AuditEntityTypes.GLOBAL_PARAMETER, entry.getEntityType());
        assertEquals("PAR-26", entry.getEntityKey());
        assertEquals(AuditActorKind.SYSTEM.name(), entry.getActorKind());
        assertEquals("SYSTEM", entry.getActorId());
        assertNull(entry.getOldValue());
        assertEquals(List.of("frc.utn.edu.ar"), entry.getNewValue());
        assertEquals("Initial organization email domain rules", entry.getReason());
    }

    /** Verifies platform-wide parameter updates remain outside organization audit_entry. */
    @Test
    @DisplayName("Platform-level parameter update writes zero organization audit entries")
    void update_platformParameterWithoutOrganization_writesZeroAuditEntries() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        clearAuditAndOutbox();

        // WHEN
        try {
            parameters.update(PARAMETER_KEY, UpdateParameterRequestDto.builder()
                    .value(UPDATED_VALUE).reason("Platform update").build(), null, ACTOR_ID);

            // THEN
            assertEquals(0L, entries.count());
        } finally {
            parameters.update(PARAMETER_KEY, UpdateParameterRequestDto.builder()
                    .value(ORIGINAL_VALUE).reason("Restore baseline").build(), null, ACTOR_ID);
        }
    }

    /** Verifies a failure after the real audit INSERT rolls everything back.
     * @param action administrative action to exercise
     */
    @ParameterizedTest
    @EnumSource(Action.class)
    @DisplayName("A failure after recording rolls back the action, audit entry and all outbox rows")
    void action_failureAfterRecord_rollsBackAuditAndOutbox(Action action) {
        // GIVEN
        prepare(action);
        long historyBefore = countHistory();
        AuditRecorder target = AopTestUtils.getUltimateTargetObject(recorder);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            entries.flush();
            assertEquals(1L, entries.count());
            assertEquals(action.outboxRows(), countOutbox());
            throw new IllegalStateException("Failure after audit write");
        }).when(target).record(any(AuditRecord.class));

        // WHEN
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> perform(action));

        // THEN
        assertEquals("Failure after audit write", failure.getMessage());
        assertEquals(0L, entries.count());
        assertEquals(0L, countOutbox());
        assertEquals(historyBefore, countHistory());
        switch (action) {
            case UPDATE -> assertEquals(ORIGINAL_VALUE, parameters.findByKey(PARAMETER_KEY).getValue());
            case REMOVE -> assertEquals(UPDATED_VALUE, parameters.findByKey(PARAMETER_KEY).getValue());
            case DEPRECATE -> assertEquals("ACTIVE", definitions.getDefinitionByKey(DEFINITION_KEY).getStatus());
            case CREATE -> assertEquals(0L, jdbc.queryForObject(
                    "SELECT count(*) FROM administration.organization_parameter_definition", Long.class));
            case SETTING -> assertEquals("dd/MM/yyyy HH:mm", settings.findAll().stream()
                    .filter(setting -> SETTING_KEY.equals(setting.getKey())).findFirst().orElseThrow().getValue());
            default -> throw new IllegalStateException("Unknown audit action");
        }
        verify(target).record(any(AuditRecord.class));
    }

    /** Seeds only the prerequisite state, then isolates the observed action.
     * @param action administrative action
     */
    private void prepare(Action action) {
        if (action == Action.REMOVE) {
            perform(Action.UPDATE);
        } else if (action == Action.DEPRECATE) {
            perform(Action.CREATE);
        }
        clearAuditAndOutbox();
        AuditRecorder target = AopTestUtils.getUltimateTargetObject(recorder);
        clearInvocations(target);
    }

    /** Executes the public use case, allowing Spring to own the transaction.
     * @param action administrative action
     */
    private void perform(Action action) {
        switch (action) {
            case UPDATE -> parameters.update(PARAMETER_KEY, UpdateParameterRequestDto.builder()
                    .value(UPDATED_VALUE).reason("  tune  ").build(), null, ACTOR_ID);
            case REMOVE -> parameters.deleteByKey(PARAMETER_KEY, ACTOR_ID);
            case DEPRECATE -> parameters.deleteByKey(DEFINITION_KEY, ACTOR_ID);
            case CREATE -> definitions.createDefinition(ParameterDefinitionRequestDto.builder()
                    .paramKey(DEFINITION_KEY).name(DEFINITION_NAME).parameterType("COURSE").valueType("INTEGER")
                    .defaultValue(ORIGINAL_VALUE).build(), ACTOR_ID);
            case SETTING -> settings.update(SETTING_KEY, "yyyy-MM-dd", ACTOR_ID);
            default -> throw new IllegalStateException("Unknown audit action");
        }
    }

    /** Disables the truncate guard only during test fixture cleanup. */
    private void clearAuditAndOutbox() {
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry, administration.outbox_message");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    /** Counts every outbox topic, including parameter configuration events.
     * @return number of pending outbox rows
     */
    private long countOutbox() {
        return jdbc.queryForObject("SELECT count(*) FROM administration.outbox_message", Long.class);
    }

    /** Counts history rows independently of the JPA persistence context.
     * @return organization history size
     */
    private long countHistory() {
        return jdbc.queryForObject("SELECT count(*) FROM administration.organization_parameter_history", Long.class);
    }

    /** Phase-one actions and their expected immutable snapshots. */
    private enum Action {
        /** Changes a catalogue parameter for the organization. */
        UPDATE,
        /** Removes an organization override. */
        REMOVE,
        /** Deprecates an organization-owned definition. */
        DEPRECATE,
        /** Creates an organization-owned definition. */
        CREATE,
        /** Changes an organization system setting. */
        SETTING;

        /** Returns the unchanged Kafka audit action.
         * @return audit action constant
         */
        String eventType() {
            return switch (this) {
                case UPDATE -> AuditActions.PARAMETER_CHANGED;
                case REMOVE, DEPRECATE -> AuditActions.PARAMETER_DELETED;
                case CREATE -> AuditActions.PARAMETER_DEFINITION_CREATED;
                case SETTING -> AuditActions.SYSTEM_SETTING_CHANGED;
            };
        }

        /** Returns the audited entity category.
         * @return entity type constant
         */
        String entityType() {
            return switch (this) {
                case UPDATE, REMOVE -> AuditEntityTypes.GLOBAL_PARAMETER;
                case CREATE, DEPRECATE -> AuditEntityTypes.PARAMETER_DEFINITION;
                case SETTING -> AuditEntityTypes.SYSTEM_SETTING;
            };
        }

        /** Returns the entity key.
         * @return parameter or setting key
         */
        String key() {
            return switch (this) {
                case UPDATE, REMOVE -> PARAMETER_KEY;
                case CREATE, DEPRECATE -> DEFINITION_KEY;
                case SETTING -> SETTING_KEY;
            };
        }

        /** Resolves the label from the same catalogue as the use case.
         * @param jdbc database assertions
         * @return current entity name
         */
        String label(JdbcTemplate jdbc) {
            if (this == CREATE || this == DEPRECATE) {
                return DEFINITION_NAME;
            }
            if (this == SETTING) {
                return jdbc.queryForObject("SELECT name FROM administration.system_setting WHERE setting_key = ?",
                        String.class, SETTING_KEY);
            }
            return jdbc.queryForObject("SELECT name FROM administration.global_parameter WHERE param_key = ?",
                    String.class, PARAMETER_KEY);
        }

        /** Returns the plain snapshot before the action.
         * @return original value, or null for creation
         */
        Object oldValue() {
            return switch (this) {
                case UPDATE, DEPRECATE -> ORIGINAL_VALUE;
                case REMOVE -> UPDATED_VALUE;
                case CREATE -> null;
                case SETTING -> "dd/MM/yyyy HH:mm";
            };
        }

        /** Returns the plain snapshot after the action.
         * @return replacement value, or null for deprecation
         */
        Object newValue() {
            return switch (this) {
                case UPDATE -> UPDATED_VALUE;
                case REMOVE -> ORIGINAL_VALUE;
                case DEPRECATE, CREATE -> null;
                case SETTING -> "yyyy-MM-dd";
            };
        }

        /** Returns the action's normalized reason.
         * @return reason, or null for system settings
         */
        String reason() {
            return switch (this) {
                case UPDATE -> "tune";
                case REMOVE -> "OVERRIDE_REMOVED";
                case DEPRECATE -> "ORGANIZATION_PARAMETER_DELETED";
                case CREATE -> "Initial organization parameter definition creation";
                case SETTING -> null;
            };
        }

        /** Returns the full expected outbox size.
         * @return number of Kafka events in the same transaction
         */
        long outboxRows() {
            return switch (this) {
                case CREATE -> DEFINITION_OUTBOX_ROWS;
                case SETTING -> 1L;
                default -> PARAMETER_OUTBOX_ROWS;
            };
        }
    }
}
