package ar.edu.utn.frc.tup.p4.configs;

import java.nio.charset.StandardCharsets;
import ar.edu.utn.frc.tup.p4.administration.controllers.ParameterController;
import ar.edu.utn.frc.tup.p4.administration.controllers.ParameterExportController;
import ar.edu.utn.frc.tup.p4.administration.controllers.audit.AdministrativeAuditController;
import ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration.LlmActiveCalibrationController;
import ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration.LlmCalibrationProfileController;
import ar.edu.utn.frc.tup.p4.administration.controllers.llm.calibration.LlmCalibrationRunController;
import ar.edu.utn.frc.tup.p4.administration.controllers.llm.provider.LlmProviderController;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.ActiveModelCalibrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditQueryService;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterExportService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmActiveCalibrationService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderService;
import ar.edu.utn.frc.tup.p4.reporting.controllers.IngestionReportController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.contracts.ReadContractController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic.ReportMetricController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic.ReportTemplateController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.kpi.CsatKpiController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.kpi.CsatKpiExportController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.overview.PlatformOverviewController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.panel.PlatformTeacherPanelController;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiService;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformOverviewService;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformTeacherPanelService;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestedEventQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportMetricCatalogService;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportTemplateService;
import ar.edu.utn.frc.tup.p4.reporting.services.contracts.ReadContractService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.context.WebApplicationContext;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Authorization matrix of the Backoffice (S2 2.4): every current endpoint
 * against every principal the API Gateway v3 can send. Requests go through
 * the real filter, SecurityConfig and ErrorApi handlers; only the services
 * behind the controllers are mocked. New endpoints join as they merge.
 */
@Tag("integration")
@SpringBootTest(properties = {
        // Gateway v3 prefixes, pinned here because the shared test properties
        // do not define them and several controllers map them without default.
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
class AuthorizationMatrixIntegrationTest {

    // Columns of the matrix, in the order the expected statuses are listed.
    enum Principal {
        ADMIN, GESTOR, PROFESSOR, STUDENT,
        SERVICE_WITH_MS_AND_SCOPE, SERVICE_WITH_SCOPE_WITHOUT_MS, SERVICE_WITH_MS_WITHOUT_SCOPE,
        ANONYMOUS;

        /** Adds the identity headers the Gateway injects for this principal. */
        MockHttpServletRequestBuilder apply(MockHttpServletRequestBuilder request) {
            return switch (this) {
                case ADMIN, GESTOR, PROFESSOR, STUDENT -> request
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + name().toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                        .header("X-User-Roles", name());
                case SERVICE_WITH_MS_AND_SCOPE -> service(request, "MS,READ_PARAMS");
                case SERVICE_WITH_SCOPE_WITHOUT_MS -> service(request, "READ_PARAMS");
                case SERVICE_WITH_MS_WITHOUT_SCOPE -> service(request, "MS");
                case ANONYMOUS -> request;
            };
        }

        private static MockHttpServletRequestBuilder service(MockHttpServletRequestBuilder request, String scopes) {
            return request
                    .header("X-Principal-Type", "service")
                    .header("X-Service-Id", "challenge-service")
                    .header("X-Service-Scopes", scopes);
        }
    }

    private static final String CREDENTIAL = "/provider-credentials/3f1c2b7e-8a4d-4f0e-9b61-2d5c7a9e1f00";

    private static final String TEMPLATE = "{\"name\": \"Weekly approval\", \"course_id\": \"C-1\", "
            + "\"config\": {\"course_id\": \"C-1\", \"metrics\": [\"APPROVAL_RATE\"]}}";

    // Rows of the matrix. Expected statuses follow the Principal order:
    // ADMIN, GESTOR, PROFESSOR, STUDENT, MS+scope, scope without MS,
    // MS without scope, anonymous. GESTOR reaches dynamic report reads; services enforce course scope.
    // A service token carries no X-User-Id: the PUT still answers 403 because
    // ParameterController no longer requires that header before @PreAuthorize.
    enum Endpoint {
        PARAMETERS_LIST(HttpMethod.GET, ParameterController.class, "", null,
                200, 403, 200, 403, 200, 403, 403, 401),
        PARAMETER_BY_KEY(HttpMethod.GET, ParameterController.class, "/PAR-13", null,
                200, 403, 200, 403, 200, 403, 403, 401),
        PARAMETER_HISTORY(HttpMethod.GET, ParameterController.class, "/PAR-13/history", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        // Parameters download: ADMIN only. A PROFESSOR reads the catalog but
        // does not download it, and a service has no use for a file.
        PARAMETERS_EXPORT(HttpMethod.GET, ParameterExportController.class, "/export?type=SYSTEM", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        PARAMETER_UPDATE(HttpMethod.PUT, ParameterController.class, "/PAR-13",
                "{\"value\": 4, \"reason\": \"Adjusted after teacher feedback\"}",
                200, 403, 403, 403, 403, 403, 403, 401),
        AUDIT_LIST(HttpMethod.GET, AdministrativeAuditController.class, "", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        REPORTS_FRESHNESS(HttpMethod.GET, IngestionReportController.class, "/health/freshness", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        REPORTS_INGESTED_EVENTS(HttpMethod.GET, IngestionReportController.class, "/ingestion/events", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        REPORTS_READ_CONTRACTS(HttpMethod.GET, ReadContractController.class, "/contracts", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        // Course KPIs: the controller only opens the door to ADMIN and PROFESSOR;
        // that a PROFESSOR gets 403 for a course they do not teach is decided
        // by ReportScopeResolver inside the (mocked) service.
        REPORTS_COURSE_KPIS(HttpMethod.GET, CsatKpiController.class, "/courses/C-1/kpis", null,
                200, 403, 200, 403, 403, 403, 403, 401),
        REPORTS_PLATFORM_KPIS(HttpMethod.GET, CsatKpiController.class, "/platform", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        // Platform overview (B3): the same door as the platform KPIs, ADMIN only.
        REPORTS_PLATFORM_OVERVIEW(HttpMethod.GET, PlatformOverviewController.class, "/platform/overview", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        // Teacher panel of every course (HU12): ADMIN only; a PROFESSOR keeps the
        // panel of each course they teach, never the whole platform.
        REPORTS_PLATFORM_TEACHER_PANEL(HttpMethod.GET, PlatformTeacherPanelController.class, "/platform/teacher",
                null, 200, 403, 403, 403, 403, 403, 403, 401),
        // KPI downloads (HU22): the same doors as the JSON views above.
        REPORTS_COURSE_KPIS_EXPORT(HttpMethod.GET, CsatKpiExportController.class, "/courses/C-1/kpis/export",
                null, 200, 403, 200, 403, 403, 403, 403, 401),
        REPORTS_PLATFORM_KPIS_EXPORT(HttpMethod.GET, CsatKpiExportController.class, "/platform/kpis/export",
                null, 200, 403, 403, 403, 403, 403, 403, 401),
        // Metric catalog (US-15): report readers see metadata, never course data.
        REPORTS_METRICS(HttpMethod.GET, ReportMetricController.class, "/metrics", null,
                200, 200, 200, 403, 403, 403, 403, 401),
        // Saved templates (US-15): GESTOR reads owned templates from managed courses only.
        // GESTOR also manages owned templates; the service enforces course authorization on saves.
        REPORTS_TEMPLATES_LIST(HttpMethod.GET, ReportTemplateController.class, "/templates", null,
                200, 200, 200, 403, 403, 403, 403, 401),
        REPORTS_TEMPLATE_CREATE(HttpMethod.POST, ReportTemplateController.class, "/templates", TEMPLATE,
                201, 201, 201, 403, 403, 403, 403, 401),
        REPORTS_TEMPLATE_UPDATE(HttpMethod.PUT, ReportTemplateController.class, "/templates/1", TEMPLATE,
                200, 200, 200, 403, 403, 403, 403, 401),
        REPORTS_TEMPLATE_DELETE(HttpMethod.DELETE, ReportTemplateController.class, "/templates/1", null,
                204, 204, 204, 403, 403, 403, 403, 401),
        REPORTS_TEMPLATE_FAVORITE(HttpMethod.PATCH, ReportTemplateController.class, "/templates/1/favorite",
                "{\"favorite\": true}", 200, 200, 200, 403, 403, 403, 403, 401),
        LLM_PROVIDERS(HttpMethod.GET, LlmProviderController.class, "/providers", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        LLM_CREDENTIALS(HttpMethod.GET, LlmProviderController.class, "/provider-credentials", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        LLM_CREDENTIAL_CREATE(HttpMethod.POST, LlmProviderController.class, "/provider-credentials",
                "{\"provider_key\": \"anthropic\", \"display_name\": \"Anthropic\"}",
                201, 403, 403, 403, 403, 403, 403, 401),
        LLM_CREDENTIAL_DISABLE(HttpMethod.DELETE, LlmProviderController.class, CREDENTIAL, null,
                204, 403, 403, 403, 403, 403, 403, 401),
        LLM_DISCOVER_MODELS(HttpMethod.POST, LlmProviderController.class, CREDENTIAL + "/discover-models", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        LLM_TEST_MODEL(HttpMethod.POST, LlmProviderController.class, CREDENTIAL + "/test-model",
                "{\"model_id\": \"claude-sonnet\"}",
                200, 403, 403, 403, 403, 403, 403, 401),
        // Institutional calibration profile (HU06): ADMIN only, read from T07.
        LLM_CALIBRATION_PROFILE(HttpMethod.GET, LlmCalibrationProfileController.class, "/golden-set/profile", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        // Institutional calibration runs (HU06): ADMIN only, relayed from T07.
        LLM_CALIBRATION_RUNS(HttpMethod.GET, LlmCalibrationRunController.class, "/golden-set/runs", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        LLM_CALIBRATION_RUN_START(HttpMethod.POST, LlmCalibrationRunController.class, "/golden-set/runs", null,
                202, 403, 403, 403, 403, 403, 403, 401),
        LLM_CALIBRATION_RUN(HttpMethod.GET, LlmCalibrationRunController.class,
                "/golden-set/runs/9b1e2c3a-0000-4000-8000-000000000030", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        // Calibration of the active evaluator model (HU07): ADMIN only.
        LLM_ACTIVE_CALIBRATION(HttpMethod.GET, LlmActiveCalibrationController.class,
                "/models/active/calibration", null,
                200, 403, 403, 403, 403, 403, 403, 401),
        PING(HttpMethod.GET, null, "/ping", null,
                200, 200, 200, 200, 200, 200, 200, 200),
        PUBLIC_PING(HttpMethod.GET, null, "${app.api.public-path}/ping", null,
                200, 200, 200, 200, 200, 200, 200, 200);

        private final HttpMethod method;
        private final Class<?> controller;
        private final String suffix;
        private final String body;
        private final int[] expected;

        Endpoint(HttpMethod method, Class<?> controller, String suffix, String body, int... expected) {
            this.method = method;
            this.controller = controller;
            this.suffix = suffix;
            this.body = body;
            this.expected = expected;
        }

        int expectedFor(Principal principal) {
            return expected[principal.ordinal()];
        }
    }

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private Environment environment;

    @MockitoBean
    private GlobalParameterService parameterService;

    @MockitoBean
    private ParameterExportService parameterExportService;

    @MockitoBean
    private AdministrativeAuditQueryService administrativeAuditQueryService;

    @MockitoBean
    private IngestionStatsQuery ingestionStatsQuery;

    @MockitoBean
    private IngestedEventQuery ingestedEventQuery;

    @MockitoBean
    private LlmProviderService llmProviderService;

    @MockitoBean
    private LlmActiveCalibrationService llmActiveCalibrationService;

    @MockitoBean
    private LlmCalibrationService llmCalibrationService;

    @MockitoBean
    private ReadContractService readContractService;

    @MockitoBean
    private CsatKpiService csatKpiService;

    @MockitoBean
    private CsatKpiExportService csatKpiExportService;

    @MockitoBean
    private PlatformOverviewService platformOverviewService;

    @MockitoBean
    private PlatformTeacherPanelService platformTeacherPanelService;

    @MockitoBean
    private ReportMetricCatalogService reportMetricCatalogService;

    @MockitoBean
    private ReportTemplateService reportTemplateService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
        // The create endpoint builds its Location header from the new credential.
        when(llmProviderService.createCredential(any())).thenReturn(
                ProviderCredentialSummaryDto.builder().credentialId(UUID.randomUUID()).build());
        // The create endpoint builds its Location header from the new template id.
        when(reportTemplateService.create(any(), any())).thenReturn(ReportTemplateDto.builder().id(1L).build());
        // A profile that exists answers 200; without one the endpoint answers 204.
        when(llmCalibrationService.getInstitutionalProfile())
                .thenReturn(Optional.of(Map.of("goldenSetVersionId", "g-1")));
        // The KPI downloads build their headers from the file the service returns.
        ExportDownloadDto kpiFile = ExportDownloadDto.builder()
                .fileName("export_csat_kpis.csv").contentType("text/csv; charset=UTF-8").content(new byte[0]).build();
        when(csatKpiExportService.exportCourse(any(), any())).thenReturn(kpiFile);
        when(csatKpiExportService.exportPlatform(any())).thenReturn(kpiFile);
        // The parameters download builds its headers from the file the service returns.
        when(parameterExportService.export(any(), any())).thenReturn(kpiFile);
        // An active model answers 200; without one the endpoint answers 204.
        when(llmActiveCalibrationService.getActiveModelCalibration())
                .thenReturn(Optional.of(ActiveModelCalibrationDto.builder().build()));
    }

    static Stream<Arguments> matrix() {
        return Arrays.stream(Endpoint.values())
                .flatMap(endpoint -> Arrays.stream(Principal.values())
                        .map(principal -> Arguments.of(endpoint, principal, endpoint.expectedFor(principal))));
    }

    /** Resolves the path from the controller mapping, so it follows app.api.* moves. */
    private String pathOf(Endpoint endpoint) {
        if (endpoint.controller == null) {
            return environment.resolveRequiredPlaceholders(endpoint.suffix);
        }
        RequestMapping mapping = endpoint.controller.getAnnotation(RequestMapping.class);
        return environment.resolveRequiredPlaceholders(mapping.value()[0]) + endpoint.suffix;
    }

    private MockHttpServletRequestBuilder requestFor(Endpoint endpoint) {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(endpoint.method, pathOf(endpoint));
        if (endpoint.method == HttpMethod.PUT) {
            request.header("Idempotency-Key", UUID.randomUUID().toString());
        }
        if (endpoint.body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(endpoint.body);
        }
        return request;
    }

    @ParameterizedTest(name = "{0} as {1} -> {2}")
    @MethodSource("matrix")
    @DisplayName("Every endpoint answers each Gateway principal with the agreed status")
    void endpoint_asPrincipal_returnsExpectedStatus(Endpoint endpoint, Principal principal, int expected)
            throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = principal.apply(requestFor(endpoint));

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().is(expected));
        if (expected >= 400) {
            result.andExpect(jsonPath("$.status").value(expected));
            verifyNoInteractions(parameterService, parameterExportService, administrativeAuditQueryService,
                    ingestionStatsQuery, ingestedEventQuery, llmProviderService, llmCalibrationService,
                    readContractService, csatKpiService, reportMetricCatalogService, reportTemplateService,
                    platformTeacherPanelService);
        }
    }
}
