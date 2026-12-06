package ar.edu.utn.frc.tup.p4.administration.controllers.audit;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditEntryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditPageDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditQueryService;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests of the administrative audit endpoint (S2 2.2 and 2.5).
 * Requests go through the real Gateway filter, SecurityConfig and the
 * ErrorApi handlers; only the audit query service is mocked, at the boundary
 * of the controller.
 */
@Tag("integration")
@DisplayName("Administrative audit controller")
@RequiredArgsConstructor
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@SpringBootTest(properties = {
        // Gateway v3 prefixes, pinned here because the shared test properties
        // do not define them and several controllers map them without default.
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
class AdministrativeAuditControllerTest {

    /** Principal identifier used by the sample page and query filter. */
    private static final String ADMIN_ID = "c0c5941e-b886-5f54-944d-cad965f6909f";

    /** Course associated with the sample audit entry. */
    private static final UUID COURSE_ID = UUID.fromString("650dbf23-6f93-4e92-8f50-210fbd4c34f1");

    /** Real MVC and security application context. */
    private final WebApplicationContext webApplicationContext;

    /** Application properties used to resolve the audit route. */
    private final Environment environment;

    /** Audit reader behind the controller, mocked at its boundary. */
    @MockitoBean
    private AdministrativeAuditQueryService auditQueryService;

    /** Request client configured with the real security chain. */
    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    /** Resolves the controller path so the test follows app.api.private-path. */
    private String auditPath() {
        RequestMapping mapping = AdministrativeAuditController.class.getAnnotation(RequestMapping.class);
        return environment.resolveRequiredPlaceholders(mapping.value()[0]);
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role);
    }

    private MockHttpServletRequestBuilder getAuditAs(String role) {
        return asUser(get(auditPath()), role);
    }

    private AuditPageDto samplePage() {
        AuditEntryDto entry = AuditEntryDto.builder()
                .eventId("evt-1")
                .eventType("PARAMETER_CHANGED")
                .occurredAt("2026-09-26T15:00:00Z")
                .actorId(ADMIN_ID)
                .actorKind("PERSON")
                .role("ADMIN")
                .reason("Threshold adjusted")
                .actorName("Ada Lovelace")
                .courseId(COURSE_ID)
                .source("backoffice-service")
                .payload(Map.of("resource", "PAR-13"))
                .build();
        return AuditPageDto.builder().items(List.of(entry)).total(1L).nextOffset(null).build();
    }

    private AuditPageDto beforeAndAfterPage() {
        AuditEntryDto changed = AuditEntryDto.builder()
                .eventId("evt-2")
                .eventType("PARAMETER_CHANGED")
                .entityType("GLOBAL_PARAMETER")
                .entityKey("PAR-12")
                .summaryLabel("Vidas del alumno")
                .oldValue(Map.of("initial_lives", 3, "max_lives", 3))
                .newValue(Map.of("initial_lives", 5, "max_lives", 5))
                .build();
        AuditEntryDto created = AuditEntryDto.builder()
                .eventId("evt-1")
                .eventType("PARAMETER_CHANGED")
                .entityType("GLOBAL_PARAMETER")
                .entityKey("PAR-13")
                .summaryLabel("PAR-13")
                .newValue(10)
                .build();
        return AuditPageDto.builder().items(List.of(changed, created)).total(2L).nextOffset(null).build();
    }

    private AuditQueryDto capturedQuery() {
        ArgumentCaptor<AuditQueryDto> captor = ArgumentCaptor.forClass(AuditQueryDto.class);
        verify(auditQueryService).findAuditEvents(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("GET audit writes the entity and the Before / After values in snake_case, keeping the value keys")
    void findAuditEvents_entryWithBeforeAndAfter_writesTheWireShape() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(beforeAndAfterPage());

        // WHEN
        ResultActions result = mockMvc.perform(getAuditAs("ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].entity_type").value("GLOBAL_PARAMETER"))
                .andExpect(jsonPath("$.items[0].entity_key").value("PAR-12"))
                .andExpect(jsonPath("$.items[0].summary_label").value("Vidas del alumno"))
                .andExpect(jsonPath("$.items[0].old_value.initial_lives").value(3))
                .andExpect(jsonPath("$.items[0].new_value.max_lives").value(5))
                .andExpect(jsonPath("$.items[1].old_value").value(nullValue()))
                .andExpect(jsonPath("$.items[1].new_value").value(10))
                .andExpect(jsonPath("$.items[0].entityType").doesNotExist());
    }

    @Test
    @DisplayName("GET audit as ADMIN returns the page and forwards every filter")
    void findAuditEvents_asAdminWithFilters_returnsPageAndForwardsQuery() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN")
                .param("resource", "PAR-13")
                .param("actorId", ADMIN_ID)
                .param("eventType", "PARAMETER_CHANGED")
                .param("entityType", "GLOBAL_PARAMETER")
                .param("courseId", COURSE_ID.toString())
                .param("from", "2026-09-26T00:00:00Z")
                .param("to", "2026-09-27T23:59:59Z")
                .param("limit", "20")
                .param("offset", "40");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].event_id").value("evt-1"))
                .andExpect(jsonPath("$.items[0].event_type").value("PARAMETER_CHANGED"))
                .andExpect(jsonPath("$.items[0].payload.resource").value("PAR-13"))
                .andExpect(jsonPath("$.items[0].reason").value("Threshold adjusted"))
                .andExpect(jsonPath("$.items[0].actor_name").value("Ada Lovelace"))
                .andExpect(jsonPath("$.items[0].actor_kind").value("PERSON"))
                .andExpect(jsonPath("$.items[0].actorKind").doesNotExist())
                .andExpect(jsonPath("$.items[0].course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.items[0].actorName").doesNotExist())
                .andExpect(jsonPath("$.items[0].courseId").doesNotExist())
                .andExpect(jsonPath("$.total").value(1));
        AuditQueryDto query = capturedQuery();
        assertEquals("PAR-13", query.getResource());
        assertEquals(ADMIN_ID, query.getActorId());
        assertEquals(List.of("PARAMETER_CHANGED"), query.getEventType());
        assertEquals(List.of("GLOBAL_PARAMETER"), query.getEntityType());
        assertEquals(COURSE_ID, query.getCourseId());
        assertEquals(Instant.parse("2026-09-26T00:00:00Z"), query.getFrom());
        assertEquals(Instant.parse("2026-09-27T23:59:59Z"), query.getTo());
        assertEquals(20, query.getLimit());
        assertEquals(40, query.getOffset());
    }

    @Test
    @DisplayName("GET audit binds a repeated eventType to every type, in order")
    void findAuditEvents_repeatedEventType_bindsEveryType() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN")
                .param("eventType", "PARAMETER_CHANGED")
                .param("eventType", "PARAMETER_DEFINITION_CREATED");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk());
        assertEquals(List.of("PARAMETER_CHANGED", "PARAMETER_DEFINITION_CREATED"), capturedQuery().getEventType());
    }

    @Test
    @DisplayName("GET audit splits a comma separated eventType, as the front sends it today")
    void findAuditEvents_commaSeparatedEventType_splitsTheTypes() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN")
                .param("eventType", "PARAMETER_CHANGED,ADMIN_ASSIGNED");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk());
        assertEquals(List.of("PARAMETER_CHANGED", "ADMIN_ASSIGNED"), capturedQuery().getEventType());
    }

    @Test
    @DisplayName("GET audit accepts dates with an explicit offset and keeps the instant")
    void findAuditEvents_withOffsetDate_convertsItToTheSameInstant() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN").param("from", "2026-09-26T12:00:00-03:00");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk());
        assertEquals(Instant.parse("2026-09-26T15:00:00Z"), capturedQuery().getFrom());
    }

    /** Verifies repeated entity type query parameters retain all values. */
    @Test
    @DisplayName("GET audit binds every repeated entityType")
    void findAuditEvents_repeatedEntityType_bindsEveryType() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN")
                .param("entityType", "GLOBAL_PARAMETER", "SYSTEM_SETTING");
        // WHEN
        ResultActions result = mockMvc.perform(request);
        // THEN
        result.andExpect(status().isOk());
        assertEquals(List.of("GLOBAL_PARAMETER", "SYSTEM_SETTING"), capturedQuery().getEntityType());
    }

    /** Verifies comma separated entity type query values are expanded. */
    @Test
    @DisplayName("GET audit splits comma separated entityType values")
    void findAuditEvents_commaSeparatedEntityType_splitsTheTypes() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN")
                .param("entityType", "GLOBAL_PARAMETER,SYSTEM_SETTING");
        // WHEN
        ResultActions result = mockMvc.perform(request);
        // THEN
        result.andExpect(status().isOk());
        assertEquals(List.of("GLOBAL_PARAMETER", "SYSTEM_SETTING"), capturedQuery().getEntityType());
    }

    @Test
    @DisplayName("GET audit as ADMIN without filters leaves the defaults to the service")
    void findAuditEvents_asAdminWithoutFilters_forwardsEmptyQuery() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());

        // WHEN
        ResultActions result = mockMvc.perform(getAuditAs("ADMIN"));

        // THEN
        result.andExpect(status().isOk());
        AuditQueryDto query = capturedQuery();
        assertNull(query.getResource());
        assertNull(query.getEntityType());
        assertNull(query.getCourseId());
        assertNull(query.getFrom());
        assertNull(query.getLimit());
        assertNull(query.getOffset());
    }

    @Test
    @DisplayName("GET audit as an organization ADMIN returns the page, as ADMIN does in develop")
    void findAuditEvents_asOrganizationAdmin_returnsThePage() throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN")
                .header(OrganizationContext.ORGANIZATION_HEADER, "74835f35-da31-47a0-afff-607eea7e6ec1");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
    }

    @ParameterizedTest(name = "GET audit as {0} is rejected with 403")
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR"})
    @DisplayName("GET audit with a non-ADMIN person role returns 403 ErrorApi without reading the audit")
    void findAuditEvents_asNonAdminRole_returns403(String role) throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = getAuditAs(role);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access denied: insufficient permissions"));
        verifyNoInteractions(auditQueryService);
    }

    @Test
    @DisplayName("GET audit as a microservice with MS and a scope returns 403")
    void findAuditEvents_asService_returns403() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = get(auditPath())
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", "challenge-service")
                .header("X-Service-Scopes", "MS,READ_PARAMS");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        verifyNoInteractions(auditQueryService);
    }

    @Test
    @DisplayName("GET audit without Gateway identity headers returns 401 ErrorApi")
    void findAuditEvents_withoutHeaders_returns401() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = get(auditPath());

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Missing or invalid credentials"));
        verifyNoInteractions(auditQueryService);
    }

    @ParameterizedTest(name = "{0}={1} returns 400")
    @CsvSource({
            "from, not-a-date, Parameter from has an invalid format",
            "from, 2026-09-26T00:00:00, Parameter from has an invalid format",
            "limit, many, Parameter limit has an invalid format",
            "limit, 0, limit must be between 1 and 100",
            "limit, 101, limit must be between 1 and 100",
            "courseId, not-a-uuid, Parameter courseId has an invalid format",
            "offset, -1, offset must be zero or positive"})
    @DisplayName("GET audit with an invalid filter returns 400 ErrorApi without reading the audit")
    void findAuditEvents_withInvalidFilter_returns400(String name, String value, String message) throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN").param(name, value);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(message));
        verifyNoInteractions(auditQueryService);
    }

    @ParameterizedTest(name = "sort={0} returns 400")
    @ValueSource(strings = {"summary_label", "entity_name,up", "entity_name,asc,desc", "unknown", "actor_id,asc"})
    @DisplayName("GET audit with an unknown sort field or direction returns 400 without reading the audit")
    void findAuditEvents_withInvalidSort_returns400(String sort) throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = getAuditAs("ADMIN").param("sort", sort);

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("sort must be one of occurred_at, entity_key, "
                        + "entity_name, actor_name, event_type or entity_type, optionally followed by ,asc or ,desc"));
        verifyNoInteractions(auditQueryService);
    }

    @ParameterizedTest(name = "sort={0} is forwarded")
    @ValueSource(strings = {"occurred_at", "entity_key,desc", "entity_name", "ENTITY_NAME,DESC", "actor_name,asc",
            "event_type,asc", "entity_type,desc",
            "", "  "})
    @DisplayName("GET audit forwards an allowed or blank sort to the service")
    void findAuditEvents_withAllowedSort_forwardsIt(String sort) throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());

        // WHEN
        ResultActions result = mockMvc.perform(getAuditAs("ADMIN").param("sort", sort));

        // THEN
        result.andExpect(status().isOk());
        assertEquals(sort, capturedQuery().getSort());
    }

    @Test
    @DisplayName("GET audit exposes database ordering as sort_applied true, never camelCase")
    void findAuditEvents_actorNameSort_exposesSnakeCaseFlag() throws Exception {
        // GIVEN
        AuditPageDto page = samplePage();
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(page);
        // WHEN
        ResultActions result = mockMvc.perform(getAuditAs("ADMIN").param("sort", "actor_name"));
        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.sort_applied").value(true))
                .andExpect(jsonPath("$.sortApplied").doesNotExist());
    }

    @ParameterizedTest(name = "limit={0} is accepted")
    @ValueSource(strings = {"1", "100"})
    @DisplayName("GET audit accepts the limit boundaries")
    void findAuditEvents_withLimitBoundary_returns200(String limit) throws Exception {
        // GIVEN
        when(auditQueryService.findAuditEvents(any(AuditQueryDto.class))).thenReturn(samplePage());

        // WHEN
        ResultActions result = mockMvc.perform(getAuditAs("ADMIN").param("limit", limit));

        // THEN
        result.andExpect(status().isOk());
        assertEquals(Integer.valueOf(limit), capturedQuery().getLimit());
    }

    @Test
    @DisplayName("POST on the audit history returns 405 ErrorApi with the Allow header")
    void postAudit_asAdmin_returns405() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asUser(post(auditPath()), "ADMIN");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "GET"))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.message").value("HTTP method POST is not supported by this resource"));
        verifyNoInteractions(auditQueryService);
    }

    @Test
    @DisplayName("An authenticated request to a route that does not exist returns 404 ErrorApi, not 500")
    void unknownRoute_asAdmin_returns404() throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder request = asUser(get(auditPath() + "-unknown"), "ADMIN");

        // WHEN
        ResultActions result = mockMvc.perform(request);

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Resource not found"));
    }
}
