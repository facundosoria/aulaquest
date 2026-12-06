package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.controllers.audit.AdministrativeAuditController;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.mappers.AuditEntryMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AuditExportReadService;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AdministrativeAuditQueryServiceImpl;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditExportReadServiceImpl;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.AuditExportFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Compares real HTTP rows with worker-role exports against PostgreSQL. */
@Tag("integration")
@DisplayName("Audit export and GET /audit parity")
@Testcontainers
@SpringBootTest(classes = ExportAuditParityIntegrationTest.AuditConfiguration.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class ExportAuditParityIntegrationTest {
    /** Real PostgreSQL including the worker role before V178 grants run. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withInitScript("db/audit-export-init.sql");
    /** Owning organization. */
    private static final UUID ORGANIZATION = new UUID(0, 1);
    /** Course for combined predicates. */
    private static final UUID COURSE = new UUID(0, 3);
    /** Common UTC timestamp also exercises the UUID tie-break. */
    private static final Instant BASE = Instant.parse("2026-10-01T12:00:00Z");
    /** Fixture count per tenant. */
    private static final int ROW_COUNT = 6;
    /** Stable insert independent of recorder implementation. */
    private static final String INSERT = "INSERT INTO administration.audit_entry "
            + "(id,organization_id,occurred_at,event_type,entity_type,entity_key,entity_label,actor_id,actor_name,"
            + "actor_kind,old_value,new_value,reason,course_id,source) "
            + "VALUES (?,?,?,?,?,?,?,?,?,'PERSON',null,'\"after\"'::jsonb,?,?,'parity-test')";
    /** Real HTTP controller and query service. */
    private final AdministrativeAuditController controller;
    /** Real export formatter with administration read port. */
    private final ParameterAuditRows exportRows;
    /** Administration export boundary under test for offset-probe limit enforcement. */
    private final AuditExportReadService auditReadService;
    /** Persisted filter codec. */
    private final AuditExportFilterCodec codec;
    /** Direct fixture and role management. */
    private final JdbcTemplate jdbc;
    /** Worker read transaction manager. */
    private final PlatformTransactionManager transactionManager;
    /** Shared mapper for independent response assertions. */
    private final ObjectMapper json;
    /** Time zone of exported dates. */
    private final ReportEngineProperties properties;
    /** No external directory requests during integration tests. */
    @MockitoBean
    private ExportNameResolver names;
    /** MVC boundary around the real controller. */
    private MockMvc mvc;

    /** Seeds different events, entities and tenants without history tables. */
    @BeforeEach
    void setUp() {
        GatewayIdentityTestSupport.authenticateWith("ROLE_ADMIN");
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .addPlaceholderValue("app.api.private-path", "/api/backoffice").build();
        for (int i = 0; i < ROW_COUNT; i++) {
            String event = i % 2 == 0 ? "PARAMETER_DELETED" : "PARAMETER_DEFINITION_CREATED";
            String entity = i % 2 == 0 ? "GLOBAL_PARAMETER" : "SYSTEM_SETTING";
            jdbc.update(INSERT, new UUID(0, i + 1), ORGANIZATION, OffsetDateTime.parse(BASE.toString()),
                    event, entity, "PAR-12", "Lives " + i, "staff", i % 2 == 0 ? "Zoe" : "ana",
                    "Reason " + i, COURSE);
        }
        jdbc.update(INSERT, UUID.randomUUID(), new UUID(0, 2), OffsetDateTime.parse(BASE.toString()),
                "PARAMETER_DELETED", "GLOBAL_PARAMETER", "PAR-12", "Foreign entry", "staff", "Foreign actor",
                "Reason", COURSE);
    }

    /** Releases audit fixture rows while keeping the append-only truncate trigger active after cleanup. */
    @AfterEach
    void cleanUp() {
        GatewayIdentityTestSupport.clear();
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    /** Compares all columns and order, including creation and deletion events.
     * @param combination filter and sort combination
     * @throws Exception on an HTTP or JSON failure
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    @DisplayName("Export rows equal HTTP rows for four filter combinations under the worker role")
    void build_identicalFilters_matchesAuditEndpoint(int combination) throws Exception {
        // GIVEN
        AuditExportFiltersDto filters = filters(combination);
        Object stored = codec.toColumn(filters);
        MockHttpServletRequestBuilder request = get("/api/backoffice/audit")
                .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION.toString()).param("limit", "100");
        addParameters(request, filters);
        // WHEN
        JsonNode response = json.readTree(mvc.perform(GatewayIdentityTestSupport.asUser(request, "ADMIN"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        List<List<String>> actual = transaction.execute(status -> {
            jdbc.execute("SET LOCAL ROLE backoffice_rls");
            assertThat(exportRows.hasRows(codec.toFilter(stored), ORGANIZATION)).isTrue();
            return exportRows.build(codec.toFilter(stored), codec.toSort(stored), ORGANIZATION);
        });
        // THEN
        ReportTexts texts = ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE);
        List<List<String>> expected = new ArrayList<>();
        for (JsonNode item : response.path("items")) {
            expected.add(List.of(ExportCells.formatDateTime(OffsetDateTime.parse(item.path("occurred_at").asText()),
                            properties.getZoneId()),
                    texts.get("audit.event." + item.path("event_type").asText()),
                    texts.get("audit.entity." + item.path("entity_type").asText()),
                    resource(item.path("summary_label").asText(), item.path("entity_key").asText()), "",
                    item.path("new_value").asText(), item.path("reason").asText(), item.path("actor_name").asText()));
        }
        assertThat(actual).isNotEmpty().containsExactlyElementsOf(expected);
        assertThat(actual).allSatisfy(row -> assertThat(row).doesNotContain("Foreign entry"));
        // Literal words, not the bundle again: a wrong key or rule would pass on both sides above
        assertThat(actual).extracting(row -> row.get(1))
                .isSubsetOf("Eliminación de parámetro", "Creación de parámetro");
        assertThat(actual).extracting(row -> row.get(2))
                .isSubsetOf("Parámetro global", "Configuración del sistema");
        assertThat(actual).extracting(row -> row.get(3)).allMatch(cell -> cell.matches("Lives \\d+ \\(PAR-12\\)"));
    }

    /** The resource as the export words it: the name and its key, or the key alone.
     * @param label stored name of the entity
     * @param key stored key of the entity
     * @return expected resource cell
     */
    private static String resource(String label, String key) {
        return label.isBlank() || label.equalsIgnoreCase(key) ? key : label + " (" + key + ")";
    }

    /** Verifies limit probing respects tenant scope under the worker role without full count queries. */
    @Test
    @DisplayName("exceedsLimit enforces tenant cap at exact boundary under backoffice_rls")
    void exceedsLimit_exactBoundaryUnderWorkerRole_respectsTenantAndCap() {
        // GIVEN
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        // WHEN
        Boolean atLimit = transaction.execute(status -> {
            jdbc.execute("SET LOCAL ROLE backoffice_rls");
            return auditReadService.exceedsLimit(AuditHistoryFilter.NONE, ORGANIZATION, ROW_COUNT);
        });
        Boolean overLimit = transaction.execute(status -> {
            jdbc.execute("SET LOCAL ROLE backoffice_rls");
            return auditReadService.exceedsLimit(AuditHistoryFilter.NONE, ORGANIZATION, ROW_COUNT - 1);
        });
        // THEN
        assertThat(atLimit).isFalse();
        assertThat(overLimit).isTrue();
    }

    /** Builds representative selections including R8/S8.
     * @param combination fixture selection
     * @return request filters
     */
    private static AuditExportFiltersDto filters(int combination) {
        return switch (combination) {
            case 1 -> AuditExportFiltersDto.builder().eventType(List.of("PARAMETER_DELETED")).q("PAR-12")
                    .sort("entity_name,asc").build();
            case 2 -> AuditExportFiltersDto.builder().entityType(List.of("SYSTEM_SETTING")).courseId(COURSE)
                    .actorId("staff").resource("PAR-12").from(BASE).to(BASE).sort("occurred_at,asc").build();
            case 3 -> AuditExportFiltersDto.builder()
                    .eventType(List.of("PARAMETER_DELETED", "PARAMETER_DEFINITION_CREATED"))
                    .q("Reason").sort("actor_name,desc").build();
            default -> AuditExportFiltersDto.builder().build();
        };
    }

    /** Mirrors the export request onto the endpoint query contract.
     * @param request HTTP query under construction
     * @param filters export filters
     */
    private static void addParameters(MockHttpServletRequestBuilder request, AuditExportFiltersDto filters) {
        if (filters.getEventType() != null) {
            request.param("eventType", filters.getEventType().toArray(String[]::new));
        }
        if (filters.getEntityType() != null) {
            request.param("entityType", filters.getEntityType().toArray(String[]::new));
        }
        if (filters.getCourseId() != null) {
            request.param("courseId", filters.getCourseId().toString()).param("actorId", filters.getActorId())
                    .param("resource", filters.getResource()).param("from", filters.getFrom().toString())
                    .param("to", filters.getTo().toString());
        }
        if (filters.getQ() != null) {
            request.param("q", filters.getQ());
        }
        if (filters.getSort() != null) {
            request.param("sort", filters.getSort());
        }
    }

    /** Registers PostgreSQL and the focused production audit migration.
     * @param registry test properties
     */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.jpa.show-sql", () -> "false");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.schemas", () -> "administration");
        registry.add("spring.flyway.default-schema", () -> "administration");
        registry.add("spring.flyway.baseline-on-migrate", () -> "true");
        registry.add("spring.flyway.baseline-version", () -> "177");
        registry.add("spring.flyway.target", () -> "178");
    }

    /** Isolates production query and export components from unrelated adapters. */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = AuditEntry.class)
    @EnableJpaRepositories(basePackageClasses = AuditEntryRepository.class)
    @Import({AdministrativeAuditController.class, AdministrativeAuditQueryServiceImpl.class, AuditEntryMapper.class,
            AuditExportReadServiceImpl.class, ParameterAuditRows.class, AuditExportFilterCodec.class})
    static class AuditConfiguration {
        /** Supplies the application's instant-aware JSON behavior.
         * @return JSON mapper
         */
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().registerModule(new JavaTimeModule());
        }

        /** Supplies the export date configuration.
         * @return engine defaults
         */
        @Bean
        ReportEngineProperties engineProperties() {
            return new ReportEngineProperties();
        }
    }
}