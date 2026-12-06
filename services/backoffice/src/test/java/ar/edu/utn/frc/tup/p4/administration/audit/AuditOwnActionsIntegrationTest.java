package ar.edu.utn.frc.tup.p4.administration.audit;

import ar.edu.utn.frc.tup.p4.administration.controllers.audit.AdministrativeAuditController;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelStatus;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterExportType;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterExportService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmModelService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderService;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertThresholdService;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiService;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AlertBreachTracker;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ParameterAuditRows;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ReportTexts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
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
import org.slf4j.MDC;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.administration.audit.OwnActionFixtures.BASE;
import static ar.edu.utn.frc.tup.p4.administration.audit.OwnActionFixtures.COPIES;
import static ar.edu.utn.frc.tup.p4.administration.audit.OwnActionFixtures.COURSE;
import static ar.edu.utn.frc.tup.p4.administration.audit.OwnActionFixtures.ORGANIZATION;
import static ar.edu.utn.frc.tup.p4.administration.audit.OwnActionFixtures.OTHER_ORGANIZATION;
import static ar.edu.utn.frc.tup.p4.administration.audit.OwnActionFixtures.PAGE_SIZE;
import static ar.edu.utn.frc.tup.p4.administration.audit.OwnActionFixtures.TYPES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies the phase-two checklist using real PostgreSQL audit persistence. */
@Tag("integration")
@DisplayName("Backoffice own-action audit checklist on PostgreSQL")
@Testcontainers
@SpringBootTest(classes = OwnActionsTestConfiguration.class)
@ActiveProfiles("audit-own-actions")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class AuditOwnActionsIntegrationTest {

    /** Focused schema with the unchanged production V178 migration. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withInitScript("db/audit-own-actions-init.sql");
    /** Stable request correlation from the trusted Gateway MDC. */
    private static final String REQUEST_ID = "own-actions-checklist";
    /** Shared remote model and credential reference. */
    private static final UUID REMOTE_ID = new UUID(0L, 9L);
    /** Deliberately fake secret which must never reach JSONB. */
    private static final String FAKE_KEY = "sk-fixture-DO-NOT-STORE";
    /** Non-secret configuration is also excluded from audit snapshots. */
    private static final String CONFIG_VALUE = "https://fixture.invalid/private-config";
    /** Valid initial threshold boundary. */
    private static final BigDecimal INITIAL_MIN = new BigDecimal("10.00");
    /** Valid changed threshold boundary. */
    private static final BigDecimal UPDATED_MIN = new BigDecimal("20.00");
    /** Safe model configuration must not be masked as a credential token. */
    private static final int SAMPLE_MAX_TOKENS = 100;
    /** Valid upper percentage boundary for failure-rate thresholds. */
    private static final BigDecimal MAXIMUM = new BigDecimal("90.00");
    /** Fake file content for the independent formatter boundary. */
    private static final byte[] FILE_BYTES = {1};
    /** Real HTTP controller. */
    private final AdministrativeAuditController controller;
    /** Real append-only repository. */
    private final AuditEntryRepository entries;
    /** Local action repository for rollback assertions. */
    private final AlertThresholdRepository thresholdRepository;
    /** Real transactional threshold service. */
    private final AlertThresholdService thresholds;
    /** Real T07 model orchestration. */
    private final LlmModelService models;
    /** Real T07 credential orchestration. */
    private final LlmProviderService providers;
    /** Real synchronous parameter export orchestration. */
    private final ParameterExportService parameterExports;
    /** Real synchronous CSAT export orchestration. */
    private final CsatKpiExportService csatExports;
    /** Actual formatted export reads through the administration port. */
    private final ParameterAuditRows exportRows;
    /** PostgreSQL queries and failure injection. */
    private final JdbcTemplate jdbc;
    /** Recorder fixture transaction boundary. */
    private final PlatformTransactionManager transactionManager;
    /** Historical actor name shared with the recorder. */
    private final AuditActorContext actorContext;
    /** Instant-aware response parser. */
    private final ObjectMapper json;
    /** Real recorder; the rollback test flushes through its target spy. */
    @MockitoSpyBean
    private AuditRecorder recorder;
    /** External T07 model boundary. */
    @MockitoBean
    private LlmAdminClient modelClient;
    /** External T07 credential boundary. */
    @MockitoBean
    private LlmProviderClient providerClient;
    /** Unrelated alert side effects are not under test. */
    @MockitoBean
    private AlertRepository alerts;
    /** No course lookup is needed for global threshold actions. */
    @MockitoBean
    private CourseOrganizationRepository courses;
    /** Scope authorization is covered by its dedicated integration tests. */
    @MockitoBean
    private ReportScopeResolver scopes;
    /** Breach windows are outside this work unit. */
    @MockitoBean
    private AlertBreachTracker breaches;
    /** Synchronous exports still execute their real audit transaction. */
    @MockitoBean
    private TenantContext tenant;
    /** Export input data is independent of audit persistence. */
    @MockitoBean
    private GlobalParameterService parameters;
    /** CSAT calculation is outside the audit acceptance boundary. */
    @MockitoBean
    private CsatKpiService csat;
    /** File formatting is irrelevant to the fail-closed boundary. */
    @MockitoBean
    private ExportFileWriters writers;
    /** No external directory lookup during export parity assertions. */
    @MockitoBean
    private ExportNameResolver names;
    /** HTTP adapter around Spring-managed query components. */
    private MockMvc mvc;

    /** Establishes the same trusted identity for HTTP and direct services. */
    @BeforeEach
    void setUp() {
        GatewayIdentityTestSupport.authenticateWith("ROLE_ADMIN");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION.toString());
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        actorContext.set("test-user", "Audit Administrator");
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, REQUEST_ID);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .addPlaceholderValue("app.api.private-path", "/api/backoffice").build();
        cleanTables();
    }

    /** Removes failure injection even when an assertion aborts the scenario. */
    @AfterEach
    void tearDown() {
        jdbc.execute("DROP TRIGGER IF EXISTS reject_own_action_audit ON administration.audit_entry");
        jdbc.execute("DROP FUNCTION IF EXISTS administration.reject_own_action_audit()");
        cleanTables();
        actorContext.clear();
        MDC.remove(GatewayAuthenticationFilter.MDC_REQUEST_ID);
        GatewayIdentityTestSupport.clear();
    }

    /** Checks every primary sort, ties and all pages for the fourteen types.
     * @param field public sort column
     * @param direction requested direction
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest
    @CsvSource({"occurred_at,asc", "occurred_at,desc", "entity_key,asc", "entity_key,desc",
            "entity_name,asc", "entity_name,desc", "actor_name,asc", "actor_name,desc",
            "event_type,asc", "event_type,desc", "entity_type,asc", "entity_type,desc"})
    @DisplayName("Six sort columns in both directions remain stable across every page")
    void findAuditEvents_allOwnActionTypes_returnsStablePages(String field, String direction) throws Exception {
        // GIVEN
        List<AuditEntry> rows = seed();
        List<String> expected = rows.stream().sorted(OwnActionFixtures.order(field, direction))
                .map(entry -> entry.getId().toString()).toList();
        List<String> actual = new ArrayList<>();
        // WHEN
        for (int offset = 0; offset < expected.size(); offset += PAGE_SIZE) {
            JsonNode page = request(AuditQueryDto.builder().sort(field + "," + direction)
                    .offset(offset).limit(PAGE_SIZE).build());
            List<String> pageIds = ids(page);
            actual.addAll(pageIds);
            assertThat(pageIds).containsExactlyElementsOf(expected.subList(offset,
                    Math.min(offset + PAGE_SIZE, expected.size())));
            assertThat(page.path("total").asInt()).isEqualTo(expected.size());
            assertThat(page.path("sort_applied").asBoolean()).isTrue();
            if (offset + PAGE_SIZE < expected.size()) {
                assertThat(page.path("next_offset").asInt()).isEqualTo(offset + PAGE_SIZE);
            } else {
                assertThat(page.path("next_offset").isNull()).isTrue();
            }
        }
        // THEN
        assertThat(actual).containsExactlyElementsOf(expected).doesNotHaveDuplicates();
    }

    /** Exercises search for each type, retaining the actual null reasons.
     * @param type phase-two event
     * @param field searchable field
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest(name = "{0}: q in {1}")
    @MethodSource("searchCases")
    @DisplayName("Every own-action type is searchable by key, label and historical actor")
    void findAuditEvents_textWithNullReason_matchesEveryType(List<String> type, String field) throws Exception {
        // GIVEN
        List<AuditEntry> rows = seed();
        String text = switch (field) {
            case "key" -> type.get(2);
            case "label" -> "Zulu historical";
            default -> "ana Admin";
        };
        List<String> expected = rows.stream().filter(entry -> entry.getEventType().equals(type.getFirst()))
                .filter(entry -> "key".equals(field) || "test-user".equals(entry.getActorId()))
                .sorted(OwnActionFixtures.order("occurred_at", "desc"))
                .map(entry -> entry.getId().toString()).toList();
        // WHEN
        JsonNode page = request(AuditQueryDto.builder().eventType(List.of(type.getFirst()))
                .q("  " + text.toUpperCase(Locale.ROOT) + "  ").build());
        // THEN
        assertThat(ids(page)).isNotEmpty().containsExactlyElementsOf(expected);
        assertThat(rows).allSatisfy(entry -> assertThat(entry.getReason()).isNull());
    }

    /** Proves each filter independently and combines all predicates.
     * @param filter requested selection
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest
    @ValueSource(strings = {"eventType", "entityType", "actorId", "from", "to", "courseId", "combined"})
    @DisplayName("Own-action filters and export rows use the same PostgreSQL selection")
    void findAuditEvents_filters_matchesIndependentSelectionAndExport(String filter) throws Exception {
        // GIVEN
        List<AuditEntry> rows = seed();
        AuditQueryDto query = selection(filter);
        List<AuditEntry> expected = rows.stream().filter(predicate(filter))
                .sorted(OwnActionFixtures.order("occurred_at", "desc")).toList();
        // WHEN
        JsonNode page = request(query);
        List<List<String>> exported = new TransactionTemplate(transactionManager).execute(status -> {
            jdbc.execute("SET LOCAL ROLE backoffice_rls");
            return exportRows.build(AuditHistoryFilter.of(query), query.getSort(), ORGANIZATION);
        });
        // THEN
        assertThat(ids(page)).isNotEmpty().containsExactlyElementsOf(expected.stream()
                .map(entry -> entry.getId().toString()).toList());
        assertThat(page.path("total").asInt()).isEqualTo(expected.size());
        assertThat(page.path("sort_applied").asBoolean()).isTrue();
        // The export words its cells and leaves report exports out unless the filter names them.
        ReportTexts texts = ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE);
        boolean exportsAsked = query.getEventType() != null && query.getEventType().contains("REPORT_EXPORTED");
        assertThat(exported).containsExactlyElementsOf(expected.stream()
                .filter(entry -> exportsAsked || !"REPORT_EXPORTED".equals(entry.getEventType()))
                .map(entry -> List.of(exportedDate(entry), texts.get("audit.event." + entry.getEventType()),
                        texts.get("audit.entity." + entry.getEntityType()), resource(entry), "",
                        "Habilitado: Sí", "", entry.getActorName())).toList());
    }

    /** The resource as the export words it: the name and its key, or the key alone.
     * @param entry stored audit entry
     * @return expected resource cell
     */
    private static String resource(AuditEntry entry) {
        String label = entry.getEntityLabel() == null ? "" : entry.getEntityLabel().trim();
        String key = entry.getEntityKey();
        if ("REPORT_EXPORT".equals(entry.getEntityType())) {
            return ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE).get("audit.export_type." + key);
        }
        return label.isEmpty() || label.equalsIgnoreCase(key) ? key : label + " (" + key + ")";
    }

    /** Keeps reason search compatible while phase-two writers use null.
     * @throws Exception on HTTP failure
     */
    @Test
    @DisplayName("A reason-only match is found beside null-reason own actions")
    void findAuditEvents_reasonOnly_matchesWithoutNullFailures() throws Exception {
        // GIVEN
        seed();
        AuditRecord reasonRow = AuditRecord.builder().organizationId(ORGANIZATION)
                .eventType("PARAMETER_UPDATED").entityType("GLOBAL_PARAMETER").entityKey("PAR-13")
                .actorKind(AuditActorKind.PERSON)
                .reason("Unique justification").build();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> recorder.record(reasonRow));
        // WHEN
        JsonNode page = request(AuditQueryDto.builder().q("JUSTIFICATION").build());
        // THEN
        assertThat(ids(page)).hasSize(1);
        assertThat(page.path("items").get(0).path("reason").asText()).isEqualTo("Unique justification");
    }

    /** Rejects invalid input before any local row is appended. */
    @Test
    @DisplayName("Threshold validation failure leaves no audit row")
    void createThreshold_invalidBoundary_leavesNoAuditRow() {
        // GIVEN
        AlertThresholdRequestDto invalid = thresholdRequest(BigDecimal.ONE.negate());
        // WHEN
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> thresholds.createThreshold(invalid));
        // THEN
        assertThat(failure).hasMessage("Minimum value cannot be negative");
        assertThat(entries.count()).isZero();
        assertThat(thresholdRepository.count()).isZero();
    }

    /** T07 mutation errors cannot be confused with best-effort pre-reads. */
    @Test
    @DisplayName("A failed remote model mutation leaves no audit row")
    void deployModel_upstreamFailure_leavesNoAuditRow() {
        // GIVEN
        DeployModelRequestDto request = DeployModelRequestDto.builder().credentialId(REMOTE_ID)
                .modelName("model").build();
        LlmModelException upstream = new LlmModelException(HttpStatus.BAD_GATEWAY, "T07 unavailable");
        when(modelClient.deployModel(request)).thenThrow(upstream);
        // WHEN
        LlmModelException failure = assertThrows(LlmModelException.class, () -> models.deployModel(request));
        // THEN
        assertThat(failure).isSameAs(upstream).hasMessage("T07 unavailable");
        assertThat(entries.count()).isZero();
    }

    /** Flushes the real recorder, then fails the same business transaction. */
    @Test
    @DisplayName("A failure after the actual audit insert rolls back a threshold update")
    void updateThreshold_auditFailure_rollsBackThresholdAndAudit() {
        // GIVEN
        UUID id = thresholds.createThreshold(thresholdRequest(INITIAL_MIN)).getId();
        truncateAuditEntries("administration.audit_entry");
        AuditRecorder target = AopTestUtils.getUltimateTargetObject(recorder);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            entries.flush();
            assertThat(entries.count()).isEqualTo(1L);
            throw new IllegalStateException("Failure after audit insert");
        }).when(target).record(any(AuditRecord.class));
        // WHEN
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> thresholds.updateThreshold(id, thresholdRequest(UPDATED_MIN)));
        // THEN
        assertThat(failure).hasMessage("Failure after audit insert");
        assertThat(thresholdRepository.findById(id).orElseThrow().getMinValue()).isEqualByComparingTo(INITIAL_MIN);
        assertThat(entries.count()).isZero();
    }

    /** Makes the database itself reject INSERT, including commit-time writes. */
    @Test
    @DisplayName("An audit INSERT rejected by PostgreSQL rolls back a threshold update")
    void updateThreshold_postgresInsertFailure_rollsBackThreshold() {
        // GIVEN
        UUID id = thresholds.createThreshold(thresholdRequest(INITIAL_MIN)).getId();
        truncateAuditEntries("administration.audit_entry");
        rejectAuditInserts();
        // WHEN
        DataAccessException failure = assertThrows(DataAccessException.class,
                () -> thresholds.updateThreshold(id, thresholdRequest(UPDATED_MIN)));
        // THEN
        assertThat(failure).hasStackTraceContaining("Audit insert rejected by fixture");
        assertThat(thresholdRepository.findById(id).orElseThrow().getMinValue()).isEqualByComparingTo(INITIAL_MIN);
        assertThat(entries.count()).isZero();
    }

    /** Exercises both sync services through the real export auditor.
     * @param exportType synchronous export variant
     */
    @ParameterizedTest
    @ValueSource(strings = {"PARAMETERS", "CSAT"})
    @DisplayName("Synchronous exports return no file when the PostgreSQL audit insert fails")
    void export_postgresAuditFailure_returnsNoDownload(String exportType) {
        // GIVEN
        prepareExport(exportType);
        rejectAuditInserts();
        // WHEN
        DataAccessException failure = assertThrows(DataAccessException.class, () -> export(exportType));
        // THEN
        assertThat(failure).hasStackTraceContaining("Audit insert rejected by fixture");
        assertThat(entries.count()).isZero();
    }

    /** Confirms each export normally returns a file only after one row commits.
     * @param exportType synchronous export variant
     */
    @ParameterizedTest
    @ValueSource(strings = {"PARAMETERS", "CSAT"})
    @DisplayName("Successful synchronous downloads have a committed audit row")
    void export_success_commitsBeforeReturningDownload(String exportType) {
        // GIVEN
        prepareExport(exportType);
        Instant before = Instant.now();
        // WHEN
        ExportDownloadDto download = export(exportType);
        // THEN
        assertThat(download.getContent()).isNotEmpty();
        assertThat(entries.findAll()).singleElement().satisfies(entry -> {
            assertCommon(entry, before);
            assertThat(entry.getEventType()).isEqualTo("REPORT_EXPORTED");
            assertThat(entry.getEntityKey()).isEqualTo(exportType);
        });
    }

    /** Exercises actual credential creation with secret-bearing request data. */
    @Test
    @DisplayName("Credential creation never stores secrets or configuration in JSONB")
    void createCredential_secretInRequest_persistsOnlySafeMetadata() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai").displayName("Evaluation")
                .secrets(Map.of("apiKey", FAKE_KEY)).configuration(Map.of("baseUrl", CONFIG_VALUE)).build();
        ProviderCredentialSummaryDto summary = ProviderCredentialSummaryDto.builder().credentialId(REMOTE_ID)
                .providerKey("openai").displayName("Evaluation").status("ACTIVE").build();
        when(providerClient.createProviderCredential(request)).thenReturn(summary);
        Instant before = Instant.now();
        // WHEN
        providers.createCredential(request);
        // THEN
        verify(providerClient).createProviderCredential(request);
        assertThat(entries.findAll()).singleElement().satisfies(entry -> {
            assertCommon(entry, before);
            assertThat(entry.getEntityKey()).isEqualTo("openai/Evaluation");
            assertThat(entry.getEntityLabel()).isEqualTo("Evaluation");
        });
        String snapshots = jdbc.queryForObject("SELECT coalesce(old_value::text, '') || "
                + "coalesce(new_value::text, '') FROM administration.audit_entry", String.class);
        assertThat(snapshots).contains("credentials_provided", "Evaluation")
                .doesNotContain(FAKE_KEY, CONFIG_VALUE, "apiKey", "secrets", "configuration", "baseUrl");
    }

    /** Exercises real model orchestration after successful T07 responses.
     * @param action model lifecycle action
     */
    @ParameterizedTest
    @ValueSource(strings = {"CREATED", "ACTIVATED", "DELETED"})
    @DisplayName("Each successful model lifecycle action commits one historical row")
    void modelAction_success_commitsOneSafeRow(String action) {
        // GIVEN
        LlmModelDto model = LlmModelDto.builder().id(REMOTE_ID).provider("openai")
                .modelName("model").modelVersion("v1").status(LlmModelStatus.APPROVED)
                .maxTokens(SAMPLE_MAX_TOKENS).build();
        DeployModelRequestDto request = DeployModelRequestDto.builder().credentialId(REMOTE_ID)
                .modelName("model").build();
        if ("CREATED".equals(action)) {
            when(modelClient.deployModel(request)).thenReturn(model);
        } else {
            when(modelClient.listEvaluatorModels()).thenReturn(List.of(model));
            if ("ACTIVATED".equals(action)) {
                LlmModelDto activated = LlmModelDto.builder().id(REMOTE_ID).provider("openai")
                        .modelName("model").modelVersion("v1").status(LlmModelStatus.ACTIVE).build();
                when(modelClient.activateModel(REMOTE_ID)).thenReturn(activated);
            }
        }
        Instant before = Instant.now();
        // WHEN
        switch (action) {
            case "CREATED" -> models.deployModel(request);
            case "ACTIVATED" -> models.activateModel(REMOTE_ID);
            case "DELETED" -> models.deleteModel(REMOTE_ID);
            default -> throw new IllegalArgumentException("Unknown model action: " + action);
        }
        // THEN
        assertThat(entries.findAll()).singleElement().satisfies(entry -> {
            assertCommon(entry, before);
            assertThat(entry.getEventType()).isEqualTo("LLM_MODEL_" + action);
            assertThat(entry.getEntityType()).isEqualTo("LLM_MODEL");
            assertThat(entry.getEntityKey()).isEqualTo("openai/model@v1");
            assertThat(entry.getEntityLabel()).isEqualTo("model v1 (openai)");
        });
        if ("CREATED".equals(action)) {
            Integer maxTokens = jdbc.queryForObject("SELECT (new_value->>'max_tokens')::integer "
                    + "FROM administration.audit_entry", Integer.class);
            assertThat(maxTokens).isEqualTo(SAMPLE_MAX_TOKENS);
        }
    }

    /** Uses the service's pre-read and remote mutation, not direct inserts. */
    @Test
    @DisplayName("Credential deletion preserves its previous human label")
    void disableCredential_success_commitsOneHistoricalRow() {
        // GIVEN
        ProviderCredentialSummaryDto summary = ProviderCredentialSummaryDto.builder().credentialId(REMOTE_ID)
                .providerKey("openai").displayName("Evaluation").status("ACTIVE").build();
        when(providerClient.listProviderCredentials()).thenReturn(List.of(summary));
        Instant before = Instant.now();
        // WHEN
        providers.disableCredential(REMOTE_ID);
        // THEN
        verify(providerClient).disableProviderCredential(REMOTE_ID);
        assertThat(entries.findAll()).singleElement().satisfies(entry -> {
            assertCommon(entry, before);
            assertThat(entry.getEventType()).isEqualTo("LLM_CREDENTIAL_DELETED");
            assertThat(entry.getEntityKey()).isEqualTo("openai/Evaluation");
            assertThat(entry.getEntityLabel()).isEqualTo("Evaluation");
        });
    }

    /** Exercises the real local transaction for every threshold event.
     * @param action threshold lifecycle action
     */
    @ParameterizedTest
    @ValueSource(strings = {"CREATED", "UPDATED", "DELETED"})
    @DisplayName("Each successful threshold lifecycle action commits exactly one row")
    void thresholdAction_success_commitsOneHistoricalRow(String action) {
        // GIVEN
        UUID id = null;
        if (!"CREATED".equals(action)) {
            id = thresholds.createThreshold(thresholdRequest(INITIAL_MIN)).getId();
            truncateAuditEntries("administration.audit_entry");
        }
        Instant before = Instant.now();
        // WHEN
        switch (action) {
            case "CREATED" -> thresholds.createThreshold(thresholdRequest(INITIAL_MIN));
            case "UPDATED" -> thresholds.updateThreshold(id, thresholdRequest(UPDATED_MIN));
            case "DELETED" -> thresholds.deleteThreshold(id);
            default -> throw new IllegalArgumentException("Unknown threshold action: " + action);
        }
        // THEN
        assertThat(entries.findAll()).singleElement().satisfies(entry -> {
            assertCommon(entry, before);
            assertThat(entry.getEventType()).isEqualTo("ALERT_THRESHOLD_" + action);
            assertThat(entry.getEntityKey()).isEqualTo("FAILURE_RATE");
            assertThat(entry.getEntityLabel()).isEqualTo("FAILURE_RATE");
            assertThat(entry.getCourseId()).isNull();
        });
    }

    /** Checks one conjunction for every type, including the export read port.
     * @param type phase-two event metadata
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest
    @MethodSource("eventTypes")
    @DisplayName("All fourteen types support combined filters and export parity")
    void findAuditEvents_eachTypeCombinedFilters_matchesExport(List<String> type) throws Exception {
        // GIVEN
        List<AuditEntry> rows = seed();
        AuditQueryDto query = AuditQueryDto.builder().eventType(List.of(type.getFirst()))
                .entityType(List.of(type.get(1))).actorId("test-user").courseId(COURSE)
                .from(BASE.plusSeconds(1)).to(BASE.plusSeconds(1)).q("Zulu").build();
        List<String> expected = rows.stream().filter(entry -> entry.getEventType().equals(type.getFirst()))
                .filter(entry -> COURSE.equals(entry.getCourseId()))
                .sorted(OwnActionFixtures.order("occurred_at", "desc"))
                .map(entry -> entry.getId().toString()).toList();
        // WHEN
        JsonNode page = request(query);
        List<List<String>> exported = exportRows.build(AuditHistoryFilter.of(query), ORGANIZATION);
        // THEN
        assertThat(ids(page)).isNotEmpty().containsExactlyElementsOf(expected);
        ReportTexts texts = ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE);
        assertThat(exported).hasSize(expected.size()).allSatisfy(row -> {
            assertThat(row.get(1)).isEqualTo(texts.get("audit.event." + type.getFirst()));
            assertThat(row.get(2)).isEqualTo(texts.get("audit.entity." + type.get(1)));
            assertThat(row.get(3)).contains(type.get(2));
        });
    }

    /** Numerical equality ignores decimal scale and produces no new action. */
    @Test
    @DisplayName("An unchanged threshold update leaves no new audit row")
    void updateThreshold_numericalNoOp_leavesNoAdditionalRow() {
        // GIVEN
        UUID id = thresholds.createThreshold(thresholdRequest(INITIAL_MIN)).getId();
        truncateAuditEntries("administration.audit_entry");
        // WHEN
        thresholds.updateThreshold(id, thresholdRequest(new BigDecimal("10.0")));
        // THEN
        assertThat(entries.count()).isZero();
        assertThat(thresholdRepository.count()).isEqualTo(1L);
    }

    /** Rejects duplicate creation without appending a successful action. */
    @Test
    @DisplayName("A duplicate threshold create leaves no new audit row")
    void createThreshold_duplicate_leavesNoAdditionalRow() {
        // GIVEN
        thresholds.createThreshold(thresholdRequest(INITIAL_MIN));
        truncateAuditEntries("administration.audit_entry");
        // WHEN
        BusinessConflictException failure = assertThrows(BusinessConflictException.class,
                () -> thresholds.createThreshold(thresholdRequest(INITIAL_MIN)));
        // THEN
        assertThat(failure).hasMessageContaining("A threshold already exists");
        assertThat(entries.count()).isZero();
        assertThat(thresholdRepository.count()).isEqualTo(1L);
    }

    /** Registers the same focused Flyway baseline as phase-one read tests.
     * @param registry dynamic Spring properties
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

    /** Supplies search cases without hiding event coverage in random data.
     * @return every event crossed with the nullable-reason search fields
     */
    static Stream<Arguments> searchCases() {
        return TYPES.stream().flatMap(type -> Stream.of("key", "label", "actor")
                .map(field -> Arguments.of(type, field)));
    }

    /** Supplies the exact closed phase-two event checklist.
     * @return individual event metadata arguments
     */
    static Stream<Arguments> eventTypes() {
        return TYPES.stream().map(type -> Arguments.of((Object) type));
    }

    /** Writes phase-two read fixtures through the real recorder.
     * @return visible persisted rows with generated PostgreSQL identifiers
     */
    private List<AuditEntry> seed() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (List<String> type : TYPES) {
                for (int copy = 0; copy < COPIES; copy++) {
                    recorder.record(OwnActionFixtures.record(type, copy));
                }
            }
            recorder.record(AuditRecord.builder().organizationId(OTHER_ORGANIZATION)
                    .eventType("LLM_MODEL_CREATED").entityType("LLM_MODEL").entityKey("foreign/model@v1")
                    .actorKind(AuditActorKind.PERSON).build());
        });
        return entries.findAll().stream().filter(entry -> ORGANIZATION.equals(entry.getOrganizationId())).toList();
    }

    /** Performs the public query with verified Gateway user headers.
     * @param query query parameters
     * @return parsed HTTP response
     * @throws Exception on HTTP failure
     */
    private JsonNode request(AuditQueryDto query) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/backoffice/audit")
                .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION.toString())
                .param("limit", String.valueOf(query.getLimit() == null ? AuditQueryDto.MAX_LIMIT : query.getLimit()));
        if (query.getOffset() != null) {
            request.param("offset", query.getOffset().toString());
        }
        if (query.getEventType() != null) {
            request.param("eventType", query.getEventType().toArray(String[]::new));
        }
        if (query.getEntityType() != null) {
            request.param("entityType", query.getEntityType().toArray(String[]::new));
        }
        Map<String, Object> scalars = new LinkedHashMap<>();
        scalars.put("sort", query.getSort());
        scalars.put("q", query.getQ());
        scalars.put("actorId", query.getActorId());
        scalars.put("courseId", query.getCourseId());
        scalars.put("from", query.getFrom());
        scalars.put("to", query.getTo());
        scalars.forEach((key, value) -> {
            if (value != null) {
                request.param(key, value.toString());
            }
        });
        return json.readTree(mvc.perform(GatewayIdentityTestSupport.asUser(request, "ADMIN"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** Extracts page identifiers without reusing production response mapping.
     * @param page response page
     * @return identifiers in database order
     */
    private static List<String> ids(JsonNode page) {
        List<String> result = new ArrayList<>();
        page.path("items").forEach(item -> result.add(item.path("event_id").asText()));
        return result;
    }

    /** Creates an exact boundary or conjunction selection.
     * @param filter filter scenario
     * @return public query
     */
    private static AuditQueryDto selection(String filter) {
        AuditQueryDto query = AuditQueryDto.builder().build();
        if ("eventType".equals(filter) || "combined".equals(filter)) {
            query.setEventType(List.of("LLM_MODEL_CREATED", "LLM_MODEL_DELETED"));
        }
        if ("entityType".equals(filter) || "combined".equals(filter)) {
            query.setEntityType(List.of("LLM_MODEL"));
        }
        if ("actorId".equals(filter) || "combined".equals(filter)) {
            query.setActorId("test-user");
        }
        if ("courseId".equals(filter) || "combined".equals(filter)) {
            query.setCourseId(COURSE);
        }
        if ("from".equals(filter) || "combined".equals(filter)) {
            query.setFrom(BASE.plusSeconds(1));
        }
        if ("to".equals(filter) || "combined".equals(filter)) {
            query.setTo("combined".equals(filter) ? BASE.plusSeconds(1) : BASE);
        }
        if ("combined".equals(filter)) {
            query.setQ("Zulu");
        }
        return query;
    }

    /** Computes expected membership independently of filter specifications.
     * @param filter scenario name
     * @return expected fixture membership
     */
    private static Predicate<AuditEntry> predicate(String filter) {
        Predicate<AuditEntry> events = entry -> List.of("LLM_MODEL_CREATED", "LLM_MODEL_DELETED")
                .contains(entry.getEventType());
        return switch (filter) {
            case "eventType" -> events;
            case "entityType" -> entry -> "LLM_MODEL".equals(entry.getEntityType());
            case "actorId" -> entry -> "test-user".equals(entry.getActorId());
            case "courseId" -> entry -> COURSE.equals(entry.getCourseId());
            case "from" -> entry -> !entry.getOccurredAt().isBefore(BASE.plusSeconds(1));
            case "to" -> entry -> !entry.getOccurredAt().isAfter(BASE);
            case "combined" -> events.and(entry -> COURSE.equals(entry.getCourseId())
                    && "test-user".equals(entry.getActorId()) && "LLM_MODEL".equals(entry.getEntityType())
                    && BASE.plusSeconds(1).equals(entry.getOccurredAt()) && entry.getEntityLabel().contains("Zulu"));
            default -> throw new IllegalArgumentException("Unknown filter: " + filter);
        };
    }

    /** Creates a global threshold without unrelated course ownership data.
     * @param minimum requested boundary
     * @return valid request unless the supplied boundary is invalid
     */
    private static AlertThresholdRequestDto thresholdRequest(BigDecimal minimum) {
        return AlertThresholdRequestDto.builder().indicator(AlertIndicator.FAILURE_RATE)
                .minValue(minimum).maxValue(MAXIMUM).enabled(true).build();
    }

    /** Installs a real PostgreSQL BEFORE INSERT failure. */
    private void rejectAuditInserts() {
        jdbc.execute("CREATE FUNCTION administration.reject_own_action_audit() RETURNS trigger "
                + "LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'Audit insert rejected by fixture'; END; $$");
        jdbc.execute("CREATE TRIGGER reject_own_action_audit BEFORE INSERT ON administration.audit_entry "
                + "FOR EACH ROW EXECUTE FUNCTION administration.reject_own_action_audit()");
    }

    /** Supplies harmless file bytes while keeping export auditing real.
     * @param exportType selected synchronous export
     */
    private void prepareExport(String exportType) {
        ExportFileWriter writer = mock(ExportFileWriter.class);
        when(writers.writerFor(ExportFormat.CSV)).thenReturn(writer);
        when(writer.format()).thenReturn(ExportFormat.CSV);
        when(writer.extension()).thenReturn("csv");
        when(writer.contentType()).thenReturn("text/csv");
        when(writer.write(any(ExportTable.class))).thenReturn(FILE_BYTES);
        if ("PARAMETERS".equals(exportType)) {
            when(parameters.findAll()).thenReturn(List.of());
        } else {
            when(csat.getPlatformKpis()).thenReturn(List.of());
        }
    }

    /** Dispatches the two real synchronous export use cases.
     * @param exportType requested variant
     * @return completed download, only if auditing succeeds
     */
    private ExportDownloadDto export(String exportType) {
        return "PARAMETERS".equals(exportType)
                ? parameterExports.export(ParameterExportType.SYSTEM, ExportFormat.CSV)
                : csatExports.exportPlatform(ExportFormat.CSV);
    }

    /** Asserts common identity, tenant and timestamp rules on real actions.
     * @param entry committed audit row
     * @param before instant before invoking the action
     */
    private static void assertCommon(AuditEntry entry, Instant before) {
        assertThat(entry.getOrganizationId()).isEqualTo(ORGANIZATION);
        assertThat(entry.getActorId()).isEqualTo("test-user");
        assertThat(entry.getActorName()).isEqualTo("Audit Administrator");
        assertThat(entry.getActorKind()).isEqualTo("PERSON");
        assertThat(entry.getActorRole()).isEqualTo("ADMIN");
        assertThat(entry.getCorrelationId()).isEqualTo(REQUEST_ID);
        assertThat(entry.getSource()).isEqualTo("backoffice-service");
        assertThat(entry.getOccurredAt()).isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));
    }

    /** Formats the documented export date without calling production helpers.
     * @param entry persisted fixture
     * @return expected Argentina wall time
     */
    private static String exportedDate(AuditEntry entry) {
        return DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
                .withZone(ZoneId.of("America/Argentina/Cordoba")).format(entry.getOccurredAt());
    }

    /** Uses TRUNCATE while temporarily bypassing the append-only guard. */
    private void cleanTables() {
        truncateAuditEntries("administration.audit_entry, reporting.alert_threshold");
    }

    /** Temporarily disables the append-only truncate trigger for cleanup.
     * @param tables comma-separated tables including {@code audit_entry}
     */
    private void truncateAuditEntries(String tables) {
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE " + tables);
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }
}
