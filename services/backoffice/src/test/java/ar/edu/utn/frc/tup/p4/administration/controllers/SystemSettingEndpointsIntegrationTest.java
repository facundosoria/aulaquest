package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationSystemSetting;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.SystemSetting;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationSystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.SystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.services.ReportLimits;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.administration.services.impl.ParameterChangeRecorderImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of the system settings tasks of Valentina (S3-09, S3-10, S3-11) for HU19.
 * Exercises the real HTTP endpoints (/api/backoffice/system-settings) through the Spring Security
 * chain and the Gateway header filter, with H2 persistence and optimistic locking (@Version),
 * the transactional outbox and the report limits DTO (ReportLimits). It covers the HTTP and
 * security layer; the real V36 seed and PostgreSQL are covered by the Testcontainers tests.
 */
@Tag("integration")
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"
})
@TestConstructor(autowireMode = AutowireMode.ALL)
@DisplayName("HU19 system settings endpoints integration (cross-testing Valentina S3-09, S3-10, S3-11)")
class SystemSettingEndpointsIntegrationTest {

    private static final String BASE_URL = "/api/backoffice/system-settings";
    private static final String INSTITUTIONAL_DOMAINS_KEY = "PAR-26";

    private static final String FORBIDDEN_MESSAGE = "Access denied: insufficient permissions";
    private static final String UNAUTHORIZED_MESSAGE = "Missing or invalid credentials";
    private static final String DEFAULT_LIMITS_JSON = "{\"min_days\": 7, \"default_days\": 30, \"max_days\": 180}";
    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    private final WebApplicationContext webApplicationContext;
    private final SystemSettingRepository systemSettingRepository;
    private final GlobalParameterRepository globalParameterRepository;
    private final GlobalParameterHistoryRepository globalParameterHistoryRepository;
    private final ParameterDefinitionRepository parameterDefinitionRepository;
    private final OutboxMessageRepository outboxMessageRepository;
    private final OrganizationSystemSettingRepository organizationSystemSettingRepository;
    private final OrganizationParameterRepository organizationParameterRepository;
    private final OrganizationParameterHistoryRepository organizationParameterHistoryRepository;
    private final SystemSettingService systemSettingService;
    private final ObjectMapper objectMapper;

    private MockMvc mockMvc;

    /** Effective PAR-26 value before any organization override exists. */
    private Object originalInstitutionalDomains;

    SystemSettingEndpointsIntegrationTest(WebApplicationContext webApplicationContext,
                                         SystemSettingRepository systemSettingRepository,
                                         GlobalParameterRepository globalParameterRepository,
                                         GlobalParameterHistoryRepository globalParameterHistoryRepository,
                                         ParameterDefinitionRepository parameterDefinitionRepository,
                                         OutboxMessageRepository outboxMessageRepository,
                                         OrganizationSystemSettingRepository organizationSystemSettingRepository,
                                         OrganizationParameterRepository organizationParameterRepository,
                                         OrganizationParameterHistoryRepository organizationParameterHistoryRepository,
                                         SystemSettingService systemSettingService,
                                         ObjectMapper objectMapper) {
        this.webApplicationContext = webApplicationContext;
        this.systemSettingRepository = systemSettingRepository;
        this.globalParameterRepository = globalParameterRepository;
        this.globalParameterHistoryRepository = globalParameterHistoryRepository;
        this.parameterDefinitionRepository = parameterDefinitionRepository;
        this.outboxMessageRepository = outboxMessageRepository;
        this.organizationSystemSettingRepository = organizationSystemSettingRepository;
        this.organizationParameterRepository = organizationParameterRepository;
        this.organizationParameterHistoryRepository = organizationParameterHistoryRepository;
        this.systemSettingService = systemSettingService;
        this.objectMapper = objectMapper;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        // H2 runs without Flyway; create only the PAR-26 definition, not a global value row.
        clearOrganizationOverrides();
        removeInstitutionalDomains();
        seedInstitutionalDomains();
        originalInstitutionalDomains = currentInstitutionalDomainsValue();
        resetSystemSettings();
        clearSettingsOutbox();
    }

    @AfterEach
    void tearDown() {
        // The PUT goes through GlobalParameterServiceImpl: besides the value it bumps the version,
        // writes a history row and queues a PARAMETER_CHANGED outbox row. Delete the row and its
        // traces together, so no version is left without its history.
        clearOrganizationOverrides();
        removeInstitutionalDomains();
        clearSettingsOutbox();
        systemSettingRepository.deleteAll();
        systemSettingRepository.flush();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("GET /system-settings as ADMIN returns 200 with all nine settings in order")
    void findAll_asAdmin_returns200WithAllEightSettingsInOrder() throws Exception {
        // GIVEN default seeded settings
        // WHEN
        ResultActions result = mockMvc.perform(asUser(get(BASE_URL), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(9))
                .andExpect(jsonPath("$[0].key").value("SYS-01"))
                .andExpect(jsonPath("$[0].value").value("es"))
                .andExpect(jsonPath("$[1].key").value("SYS-02"))
                .andExpect(jsonPath("$[1].value").value("America/Argentina/Cordoba"))
                .andExpect(jsonPath("$[2].key").value("SYS-03"))
                .andExpect(jsonPath("$[2].value").value("dd/MM/yyyy HH:mm"))
                .andExpect(jsonPath("$[3].key").value("SYS-04"))
                .andExpect(jsonPath("$[3].value").value("es-AR"))
                .andExpect(jsonPath("$[4].key").value("SYS-05"))
                .andExpect(jsonPath("$[4].value.min_days").value(7))
                .andExpect(jsonPath("$[4].value.default_days").value(30))
                .andExpect(jsonPath("$[4].value.max_days").value(180))
                .andExpect(jsonPath("$[5].key").value("SYS-06"))
                .andExpect(jsonPath("$[5].value").isArray())
                // SYS-06 is PAR-26, not the stale row that holds institucion.edu
                .andExpect(jsonPath("$[5].value.length()").value(((List<?>) originalInstitutionalDomains).size()))
                .andExpect(jsonPath("$[5].version").value(currentInstitutionalDomainsVersion()))
                .andExpect(jsonPath("$[6].key").value("SYS-07"))
                .andExpect(jsonPath("$[6].value").value(nullValue()))
                .andExpect(jsonPath("$[7].key").value("SYS-08"))
                .andExpect(jsonPath("$[7].value").value(nullValue()))
                .andExpect(jsonPath("$[8].key").value("SYS-09"))
                .andExpect(jsonPath("$[8].value").value("donut"));
    }

    @ParameterizedTest(name = "GET as {0} returns 200")
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR"})
    @DisplayName("GET /system-settings is open to all authenticated roles")
    void findAll_asAuthenticatedRoles_returns200(String role) throws Exception {
        // GIVEN default seeded settings
        // WHEN
        ResultActions result = mockMvc.perform(asUser(get(BASE_URL), role, UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString()));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(9));
    }

    @Test
    @DisplayName("GET /system-settings as SERVICE returns 200 with all settings")
    void findAll_asService_returns200WithAllSettings() throws Exception {
        // GIVEN default seeded settings and a service principal
        // WHEN
        ResultActions result = mockMvc.perform(asService(get(BASE_URL)));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(9));
    }

    @Test
    @DisplayName("GET /system-settings without authentication returns 401")
    void findAll_withoutAuthentication_returns401() throws Exception {
        // GIVEN no identity headers
        // WHEN
        ResultActions result = mockMvc.perform(get(BASE_URL).contentType(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-01 as ADMIN updates DB, increments version and writes outbox event")
    void update_validLanguageSys01_asAdmin_updatesDatabaseAndWritesOutbox() throws Exception {
        // GIVEN SYS-01 initial version
        int initialVersion = systemSettingRepository.findById("SYS-01").orElseThrow().getVersion();
        String body = "{\"value\": \"en\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-01"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-01"))
                .andExpect(jsonPath("$.value").value("en"))
                .andExpect(jsonPath("$.version").value(initialVersion + 1));

        OrganizationSystemSetting stored = organizationSystemSettingRepository
                .findByOrganizationIdAndSettingKey(TEST_ORGANIZATION_ID, "SYS-01").orElseThrow();
        assertEquals("en", stored.getValue());
        assertEquals(initialVersion + 1, stored.getVersion());
        assertEquals("306f8820-5530-546e-8682-d16f97b7d246", stored.getUpdatedBy());

        List<OutboxMessage> outboxList = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYS-01".equals(m.getAggregateId()) && "SYSTEM_SETTING_CHANGED".equals(m.getEventType()))
                .toList();
        assertThat(outboxList).hasSize(1);
        OutboxMessage outbox = outboxList.get(0);
        assertEquals("306f8820-5530-546e-8682-d16f97b7d246", outbox.getParamKey());

        JsonNode payload = objectMapper.readTree(outbox.getPayload()).get("payload");
        assertNotNull(payload);
        assertEquals("SYSTEM_SETTING_CHANGED", payload.get("action").asText());
        assertEquals("SYS-01", payload.get("target_key").asText());
        assertEquals("es", payload.get("old_value").get("value").asText());
        assertEquals("en", payload.get("new_value").get("value").asText());
        assertEquals("306f8820-5530-546e-8682-d16f97b7d246", payload.get("actor_id").asText());
        assertEquals("ADMIN", payload.get("actor_role").asText());
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-05 as ADMIN updates report limits and ReportLimits reflects it")
    void update_validLimitsSys05_asAdmin_updatesLimitsAndServiceReflects() throws Exception {
        // GIVEN SYS-05 default limits
        int initialVersion = systemSettingRepository.findById("SYS-05").orElseThrow().getVersion();
        String body = """
                {"value": {"min_days": 10, "default_days": 45, "max_days": 120}}
                """;

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-05"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-05"))
                .andExpect(jsonPath("$.version").value(initialVersion + 1))
                .andExpect(jsonPath("$.value.min_days").value(10))
                .andExpect(jsonPath("$.value.default_days").value(45))
                .andExpect(jsonPath("$.value.max_days").value(120));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Organization-Id", TEST_ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        ReportLimits limits = systemSettingService.findReportLimits();
        RequestContextHolder.resetRequestAttributes();
        assertEquals(10, limits.minDays());
        assertEquals(45, limits.defaultDays());
        assertEquals(120, limits.maxDays());

        List<OutboxMessage> outboxList = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYS-05".equals(m.getAggregateId()))
                .toList();
        assertThat(outboxList).hasSize(1);
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-06 as ADMIN saves the domains in PAR-26, which registration reads")
    void update_validDomainsSys06_asAdmin_savesDomainsInPar26() throws Exception {
        // GIVEN no global PAR-26 value and the legacy SYS-06 row
        int initialVersion = currentInstitutionalDomainsVersion();
        int staleRowVersion = systemSettingRepository.findById("SYS-06").orElseThrow().getVersion();
        String body = """
                {"value": ["frc.utn.edu.ar", "Gmail.com", "nueva.edu.ar"]}
                """;

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-06"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN the answer is SYS-06 with the new PAR-26 version, and domains lowercased
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-06"))
                .andExpect(jsonPath("$.version").value(initialVersion + 1))
                .andExpect(jsonPath("$.value").isArray())
                .andExpect(jsonPath("$.value[0]").value("frc.utn.edu.ar"))
                .andExpect(jsonPath("$.value[1]").value("gmail.com"))
                .andExpect(jsonPath("$.value[2]").value("nueva.edu.ar"));
        // AND this organization's PAR-26 override holds them without creating a global default.
        OrganizationParameter par26 = organizationParameterRepository
                .findByOrganizationIdAndParamKey(TEST_ORGANIZATION_ID, INSTITUTIONAL_DOMAINS_KEY).orElseThrow();
        assertEquals(List.of("frc.utn.edu.ar", "gmail.com", "nueva.edu.ar"), par26.getValue());
        assertEquals(initialVersion + 1, par26.getVersion());
        assertThat(globalParameterRepository.findByParamKey(INSTITUTIONAL_DOMAINS_KEY)).isEmpty();
        assertEquals(staleRowVersion, systemSettingRepository.findById("SYS-06").orElseThrow().getVersion());
        mockMvc.perform(asUser(get(BASE_URL), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246"))
                .andExpect(jsonPath("$[5].value[2]").value("nueva.edu.ar"));
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-06 with an invalid domain answers 400 and leaves PAR-26 alone")
    void update_invalidDomainSys06_asAdmin_returns400AndKeepsPar26() throws Exception {
        // GIVEN
        int initialVersion = currentInstitutionalDomainsVersion();

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-06"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246")
                .content("{\"value\": [\"not a domain\"]}"));

        // THEN
        result.andExpect(status().isBadRequest());
        assertEquals(initialVersion, currentInstitutionalDomainsVersion());
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-07 as ADMIN saves the logo and a null removes it")
    void update_logoSys07_asAdmin_savesAndRemovesLogo() throws Exception {
        // GIVEN no logo, and a PNG logo (its first bytes are the PNG signature)
        int initialVersion = systemSettingRepository.findById("SYS-07").orElseThrow().getVersion();
        String logo = "data:image/png;base64,iVBORw0KGgoAAAAA";

        // WHEN the admin saves it
        ResultActions saved = mockMvc.perform(asUser(put(BASE_URL + "/SYS-07"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246")
                .content("{\"value\": \"" + logo + "\"}"));

        // THEN it travels back as its data URL, in a new version
        saved.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-07"))
                .andExpect(jsonPath("$.value").value(logo))
                .andExpect(jsonPath("$.version").value(initialVersion + 1));

        // WHEN the admin removes it
        ResultActions removed = mockMvc.perform(asUser(put(BASE_URL + "/SYS-07"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246")
                .content("{\"value\": null}"));

        // THEN it travels back as null, stored as JSON null
        removed.andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(nullValue()))
                .andExpect(jsonPath("$.version").value(initialVersion + 2));
        assertEquals("null", systemSettingRepository.findById("SYS-07").orElseThrow().getValue());
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-07 with a GIF logo returns 400 and keeps no logo")
    void update_gifLogoSys07_returns400() throws Exception {
        // GIVEN
        String body = "{\"value\": \"data:image/gif;base64,R0lGODlhAQABAAAAACw=\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-07"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("data URL of an SVG, PNG or WebP image")));
        assertEquals("null", systemSettingRepository.findById("SYS-07").orElseThrow().getValue());
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-08 as ADMIN saves a favicon, and null removes it")
    void update_validFaviconAndRemoveSys08_updatesDbAndAnswersSetting() throws Exception {
        // GIVEN
        int initialVersion = systemSettingRepository.findById("SYS-08").orElseThrow().getVersion();
        String favicon = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";
        String body = "{\"value\": \"" + favicon + "\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-08"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-08"))
                .andExpect(jsonPath("$.value").value(favicon))
                .andExpect(jsonPath("$.version").value(initialVersion + 1));

        // WHEN the admin removes it
        ResultActions removed = mockMvc.perform(asUser(put(BASE_URL + "/SYS-08"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246")
                .content("{\"value\": null}"));

        // THEN it travels back as null, stored as JSON null
        removed.andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(nullValue()))
                .andExpect(jsonPath("$.version").value(initialVersion + 2));
        assertEquals("null", systemSettingRepository.findById("SYS-08").orElseThrow().getValue());
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-09 as ADMIN updates default chart type and writes outbox event")
    void update_validChartTypeSys09_asAdmin_updatesDatabaseAndWritesOutbox() throws Exception {
        // GIVEN SYS-09 initial version
        int initialVersion = systemSettingRepository.findById("SYS-09").orElseThrow().getVersion();
        String body = "{\"value\": \"bar\"}";

        // WHEN
        ResultActions result = mockMvc.perform(
                asUser(put(BASE_URL + "/SYS-09"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-09"))
                .andExpect(jsonPath("$.value").value("bar"))
                .andExpect(jsonPath("$.version").value(initialVersion + 1));

        OrganizationSystemSetting stored = organizationSystemSettingRepository
                .findByOrganizationIdAndSettingKey(TEST_ORGANIZATION_ID, "SYS-09").orElseThrow();
        assertEquals("bar", stored.getValue());
        assertEquals(initialVersion + 1, stored.getVersion());

        List<OutboxMessage> outboxList = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYS-09".equals(m.getAggregateId()) && "SYSTEM_SETTING_CHANGED".equals(m.getEventType()))
                .toList();
        assertThat(outboxList).hasSize(1);
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-09 with invalid chart type returns 400 and leaves DB untouched")
    void update_invalidChartTypeSys09_returns400() throws Exception {
        // GIVEN invalid chart type
        String body = "{\"value\": \"pie\"}";

        // WHEN
        ResultActions result = mockMvc.perform(
                asUser(put(BASE_URL + "/SYS-09"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(
                        "Value for SYS-09 must be donut, bar, bar-horizontal or table"));

        SystemSetting stored = systemSettingRepository.findById("SYS-09").orElseThrow();
        assertEquals("donut", stored.getValue());
    }

    @Test
    @DisplayName("PUT with identical value returns 200 without bumping version or generating audit outbox")
    void update_sameValue_returns200WithoutBumpingVersionOrOutbox() throws Exception {
        // GIVEN SYS-01 initial version
        int initialVersion = systemSettingRepository.findById("SYS-01").orElseThrow().getVersion();
        String body = "{\"value\": \"es\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-01"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("SYS-01"))
                .andExpect(jsonPath("$.value").value("es"))
                .andExpect(jsonPath("$.version").value(initialVersion));

        SystemSetting stored = systemSettingRepository.findById("SYS-01").orElseThrow();
        assertEquals(initialVersion, stored.getVersion());

        List<OutboxMessage> outboxList = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYS-01".equals(m.getAggregateId()))
                .toList();
        assertThat(outboxList).isEmpty();
    }

    @ParameterizedTest(name = "PUT as {0} returns 403")
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR"})
    @DisplayName("PUT /system-settings/{key} rejects any non-ADMIN role with 403 and leaves DB untouched")
    void update_asNonAdminRole_returns403AndLeavesDbUntouched(String role) throws Exception {
        // GIVEN
        int initialVersion = systemSettingRepository.findById("SYS-01").orElseThrow().getVersion();
        String body = "{\"value\": \"en\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-01"), role, UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .content(body));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));

        SystemSetting stored = systemSettingRepository.findById("SYS-01").orElseThrow();
        assertEquals("es", stored.getValue());
        assertEquals(initialVersion, stored.getVersion());

        List<OutboxMessage> outboxList = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYS-01".equals(m.getAggregateId()) && "SYSTEM_SETTING_CHANGED".equals(m.getEventType()))
                .toList();
        assertThat(outboxList).isEmpty();
    }

    @Test
    @DisplayName("PUT /system-settings/{key} as SERVICE returns 403")
    void update_asService_returns403() throws Exception {
        // GIVEN service caller attempting to modify setting
        String body = "{\"value\": \"en\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asService(put(BASE_URL + "/SYS-01")).content(body));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));

        List<OutboxMessage> outboxList = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYS-01".equals(m.getAggregateId()) && "SYSTEM_SETTING_CHANGED".equals(m.getEventType()))
                .toList();
        assertThat(outboxList).isEmpty();
    }

    @Test
    @DisplayName("PUT /system-settings/{key} without authentication returns 401")
    void update_withoutAuthentication_returns401() throws Exception {
        // GIVEN no identity headers
        String body = "{\"value\": \"en\"}";

        // WHEN
        ResultActions result = mockMvc.perform(put(BASE_URL + "/SYS-01")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
    }

    @Test
    @DisplayName("PUT /system-settings/{key} as ADMIN with blank X-User-Id returns 401")
    void update_blankXUserIdHeader_returns401() throws Exception {
        // GIVEN ADMIN credentials with blank X-User-Id header
        String body = "{\"value\": \"en\"}";

        // WHEN
        ResultActions result = mockMvc.perform(put(BASE_URL + "/SYS-01")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", "   ")
                .header("X-User-Roles", "ADMIN")
                .content(body));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
    }

    @ParameterizedTest
    @ValueSource(ints = {100, 101})
    @DisplayName("PUT rejects non-UUID actor ids before changing settings")
    void update_nonUuidActor_returns403WithoutMutation(int actorLength) throws Exception {
        // GIVEN
        SystemSetting before = systemSettingRepository.findById("SYS-01").orElseThrow();
        String originalValue = before.getValue();
        int originalVersion = before.getVersion();
        long outboxCount = outboxMessageRepository.count();

        // WHEN
        ResultActions result = mockMvc.perform(put(BASE_URL + "/SYS-01")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", "u".repeat(actorLength))
                .header("X-User-Roles", "ADMIN")
                .content("{\"value\": \"en\"}"));

        // THEN
        result.andExpect(status().isForbidden());
        SystemSetting stored = systemSettingRepository.findById("SYS-01").orElseThrow();
        assertEquals(originalValue, stored.getValue());
        assertEquals(originalVersion, stored.getVersion());
        assertEquals(outboxCount, outboxMessageRepository.count());
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-99 for unknown key returns 404")
    void update_unknownKey_returns404() throws Exception {
        // GIVEN non-existent key
        String body = "{\"value\": \"es\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-99"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("System setting not found with key: SYS-99"));
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-01 with invalid language returns 400 and leaves DB untouched")
    void update_invalidLanguageSys01_returns400() throws Exception {
        // GIVEN invalid language
        String body = "{\"value\": \"fr\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-01"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Value for SYS-01 must be es, en or pt"));

        SystemSetting stored = systemSettingRepository.findById("SYS-01").orElseThrow();
        assertEquals("es", stored.getValue());

        List<OutboxMessage> outboxList = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYS-01".equals(m.getAggregateId()) && "SYSTEM_SETTING_CHANGED".equals(m.getEventType()))
                .toList();
        assertThat(outboxList).isEmpty();
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-02 with invalid timezone returns 400")
    void update_invalidTimezoneSys02_returns400() throws Exception {
        // GIVEN invalid timezone
        String body = "{\"value\": \"Atlantis/City\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-02"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("must be an IANA time zone")));
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-03 with invalid date pattern returns 400")
    void update_invalidDatePatternSys03_returns400() throws Exception {
        // GIVEN invalid pattern lacking day/month/year
        String body = "{\"value\": \"HH:mm:ss\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-03"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("must be a date pattern with day, month and year")));
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-04 with invalid locale returns 400")
    void update_invalidLocaleSys04_returns400() throws Exception {
        // GIVEN invalid locale
        String body = "{\"value\": \"invalid-tag\"}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-04"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("must be a supported locale")));
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-05 with min_days greater than default_days returns 400")
    void update_invalidSys05Ordering_returns400() throws Exception {
        // GIVEN min_days > default_days
        String body = """
                {"value": {"min_days": 50, "default_days": 20, "max_days": 100}}
                """;

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-05"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("must keep min_days <= default_days <= max_days")));
    }

    @Test
    @DisplayName("PUT /system-settings/SYS-05 with missing fields returns 400")
    void update_invalidSys05MissingFields_returns400() throws Exception {
        // GIVEN missing default_days and max_days
        String body = """
                {"value": {"min_days": 10}}
                """;

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-05"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("needs default_days as a whole number of days")));
    }

    @Test
    @DisplayName("PUT with missing or null value returns 400")
    void update_nullValue_returns400() throws Exception {
        // GIVEN null value
        String body = "{\"value\": null}";

        // WHEN
        ResultActions result = mockMvc.perform(asUser(put(BASE_URL + "/SYS-01"), "ADMIN", "306f8820-5530-546e-8682-d16f97b7d246").content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Value is mandatory"));
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder builder,
                                                        String role,
                                                        String userId) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Organization-Id", TEST_ORGANIZATION_ID.toString())
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", role);
    }

    private static MockHttpServletRequestBuilder asService(MockHttpServletRequestBuilder builder) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Organization-Id", TEST_ORGANIZATION_ID.toString())
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", "challenge-service")
                .header("X-Service-Scopes", "MS");
    }

    private Object currentInstitutionalDomainsValue() {
        return organizationParameterRepository.findByOrganizationIdAndParamKey(
                TEST_ORGANIZATION_ID, INSTITUTIONAL_DOMAINS_KEY).map(OrganizationParameter::getValue).orElse(List.of());
    }

    private int currentInstitutionalDomainsVersion() {
        return organizationParameterRepository.findByOrganizationIdAndParamKey(
                TEST_ORGANIZATION_ID, INSTITUTIONAL_DOMAINS_KEY).map(OrganizationParameter::getVersion).orElse(0);
    }

    private void clearOrganizationOverrides() {
        List<OrganizationParameterHistory> histories = organizationParameterHistoryRepository.findAll().stream()
                .filter(history -> TEST_ORGANIZATION_ID.equals(history.getOrganizationId()))
                .toList();
        organizationParameterHistoryRepository.deleteAll(histories);
        organizationParameterHistoryRepository.flush();
        organizationParameterRepository.deleteAll(
                organizationParameterRepository.findAllByOrganizationId(TEST_ORGANIZATION_ID));
        organizationParameterRepository.flush();
        organizationSystemSettingRepository.deleteAll(
                organizationSystemSettingRepository.findAllByOrganizationId(TEST_ORGANIZATION_ID));
        organizationSystemSettingRepository.flush();
    }

    private void removeInstitutionalDomains() {
        List<GlobalParameterHistory> history = globalParameterHistoryRepository
                .findByParamKeyOrderByVersionAsc(INSTITUTIONAL_DOMAINS_KEY);
        globalParameterHistoryRepository.deleteAll(history);
        globalParameterHistoryRepository.flush();
        globalParameterRepository.findByParamKey(INSTITUTIONAL_DOMAINS_KEY)
                .ifPresent(globalParameterRepository::delete);
        globalParameterRepository.flush();
        parameterDefinitionRepository.findById(INSTITUTIONAL_DOMAINS_KEY)
                .ifPresent(parameterDefinitionRepository::delete);
        parameterDefinitionRepository.flush();
    }

    /**
     * Creates PAR-26 and its definition as V34 and V35 seed them; this H2 context runs without
     * Flyway. The PUT validates against the definition, so without it the answer would be a 404.
     */
    private void seedInstitutionalDomains() {
        parameterDefinitionRepository.saveAndFlush(ParameterDefinition.builder()
                .paramKey(INSTITUTIONAL_DOMAINS_KEY)
                .name("Dominios de mail institucional")
                .description("Dominios de mail institucional aceptados en el auto-registro de usuarios")
                .ownerMicroservice("T01_USERS")
                .parameterType("SYSTEM")
                .valueType("ARRAY")
                .validationRules(Map.of("type", "array", "min_items", 0, "rule", "email_domains"))
                .defaultValue(List.of())
                .scope("ORGANIZATION")
                .status("ACTIVE")
                .createdBy("SYSTEM_SEED")
                .createdAt(LocalDateTime.now(ZoneOffset.UTC))
                .build());
    }

    private void resetSystemSettings() {
        systemSettingRepository.deleteAll();
        systemSettingRepository.flush();
        systemSettingRepository.saveAllAndFlush(List.of(
                setting("SYS-01", "Idioma predeterminado", "es", SystemSetting.TYPE_TEXT),
                setting("SYS-02", "Zona horaria de referencia", "America/Argentina/Cordoba", SystemSetting.TYPE_TEXT),
                setting("SYS-03", "Formato de fecha y hora", "dd/MM/yyyy HH:mm", SystemSetting.TYPE_TEXT),
                setting("SYS-04", "Configuración regional numérica", "es-AR", SystemSetting.TYPE_TEXT),
                setting("SYS-05", "Límites de rango de reportes", DEFAULT_LIMITS_JSON, SystemSetting.TYPE_JSON),
                setting("SYS-06", "Dominio institucional", "[\"institucion.edu\"]", SystemSetting.TYPE_JSON),
                setting("SYS-07", "Logotipo de la organizacion", "null", SystemSetting.TYPE_JSON),
                setting("SYS-08", "Favicon de la organizacion", "null", SystemSetting.TYPE_JSON),
                setting("SYS-09", "Tipo de gráfico predeterminado", "donut", SystemSetting.TYPE_TEXT)
        ));
    }

    private static SystemSetting setting(String key, String name, String value, String valueType) {
        return SystemSetting.builder()
                .settingKey(key)
                .name(name)
                .description("Seed description for " + key)
                .value(value)
                .valueType(valueType)
                .updatedBy("SYSTEM_SEED")
                .updatedAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private void clearSettingsOutbox() {
        List<OutboxMessage> stale = outboxMessageRepository.findAll().stream()
                .filter(m -> "SYSTEM_SETTING_CHANGED".equals(m.getEventType())
                        || (ParameterChangeRecorderImpl.EVENT_TYPE.equals(m.getEventType())
                        && INSTITUTIONAL_DOMAINS_KEY.equals(m.getParamKey())))
                .toList();
        outboxMessageRepository.deleteAll(stale);
    }
}
