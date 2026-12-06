package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the saved templates (US-15). The roles (@PreAuthorize) are
 * covered by the authorization matrix and the privacy rules by the service, so
 * here only the shape, the validation and the error mapping are checked.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class ReportTemplateControllerTest {

    private static final String TEMPLATES_URL = "/api/backoffice/reports/templates";

    private static final String OWNER = "usr-professor-1";

    private static final String VALID_BODY = """
            {"name": "Weekly approval", "course_id": "C-1",
             "config": {"course_id": "C-1", "metrics": ["APPROVAL_RATE"], "group_by": ["WEEK"]}}""";

    @Mock
    private ReportTemplateService reportTemplateService;

    private MockMvc mockMvc;

    private final Principal caller = () -> OWNER;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ReportTemplateController(reportTemplateService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static ReportTemplateDto saved(long id) {
        return ReportTemplateDto.builder().id(id).name("Weekly approval").courseId("C-1")
                .config(ReportConfigDto.builder().courseId("C-1").metrics(List.of(ReportMetric.APPROVAL_RATE)).build())
                .favorite(false).build();
    }

    // ---------------------------------------------------------------- list

    @Test
    @DisplayName("GET /templates answers 200 with the templates of the caller")
    void list_caller_returns200WithTheirTemplates() throws Exception {
        // GIVEN
        when(reportTemplateService.list(OWNER)).thenReturn(List.of(saved(1L), saved(2L)));

        // WHEN
        ResultActions result = mockMvc.perform(get(TEMPLATES_URL).principal(caller).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].config.metrics[0]").value("APPROVAL_RATE"))
                .andExpect(jsonPath("$[0].favorite").value(false));
    }

    // -------------------------------------------------------------- create

    @Test
    @DisplayName("POST /templates answers 201 with the saved template and the location of the new one")
    void create_validTemplate_returns201WithLocation() throws Exception {
        // GIVEN
        when(reportTemplateService.create(eq(OWNER), any(ReportTemplateDto.class))).thenReturn(saved(7L));

        // WHEN
        ResultActions result = mockMvc.perform(post(TEMPLATES_URL).principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isCreated())
                .andExpect(header().string("Location", TEMPLATES_URL + "/7"))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.name").value("Weekly approval"));
        ArgumentCaptor<ReportTemplateDto> sent = ArgumentCaptor.forClass(ReportTemplateDto.class);
        verify(reportTemplateService).create(eq(OWNER), sent.capture());
        assertEquals("C-1", sent.getValue().getCourseId());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "{\"name\": \"\", \"config\": {\"metrics\": [\"APPROVAL_RATE\"]}}",
            "{\"name\": \"   \", \"config\": {\"metrics\": [\"APPROVAL_RATE\"]}}",
            "{\"config\": {\"metrics\": [\"APPROVAL_RATE\"]}}",
            "{\"name\": \"Ok\"}",
            "{\"name\": \"Ok\", \"config\": {\"metrics\": []}}",
            "{\"name\": \"Ok\", \"config\": {\"metrics\": [\"NOT_A_METRIC\"]}}",
            "{\"name\": \"Ok\", \"config\": {\"metrics\": [\"APPROVAL_RATE\"], \"group_by\": [\"TEACHER\"]}}",
            "{\"name\": \"Ok\", \"config\": {\"metrics\": [\"APPROVAL_RATE\"], \"from\": \"2026-10-02\", \"to\": \"2026-10-01\"}}",
            "{\"name\": \"Ok\", \"config\": {\"metrics\": [\"APPROVAL_RATE\"], \"risk_levels\": [\"PURPLE\"]}}",
            "not json"})
    @DisplayName("POST /templates answers 400 for an invalid template and never calls the service")
    void create_invalidTemplate_returns400(String body) throws Exception {
        // GIVEN: a body that breaks the allow-list or the validation rules

        // WHEN
        ResultActions result = mockMvc.perform(post(TEMPLATES_URL).principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content(body).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(reportTemplateService);
    }

    @Test
    @DisplayName("A name longer than 100 characters answers 400")
    void create_nameTooLong_returns400() throws Exception {
        // GIVEN
        String body = "{\"name\": \"" + "x".repeat(101) + "\", \"config\": {\"metrics\": [\"APPROVAL_RATE\"]}}";

        // WHEN
        ResultActions result = mockMvc.perform(post(TEMPLATES_URL).principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content(body).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isBadRequest());
        verifyNoInteractions(reportTemplateService);
    }

    @Test
    @DisplayName("POST /templates answers 403 when the caller may not use the course")
    void create_foreignCourse_returns403() throws Exception {
        // GIVEN
        when(reportTemplateService.create(eq(OWNER), any(ReportTemplateDto.class)))
                .thenThrow(new AccessDeniedException("denied"));

        // WHEN
        ResultActions result = mockMvc.perform(post(TEMPLATES_URL).principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
    }

    // -------------------------------------------------------------- update

    @Test
    @DisplayName("PUT /templates/{id} answers 200 with the replaced template")
    void update_ownTemplate_returns200() throws Exception {
        // GIVEN
        when(reportTemplateService.update(eq(OWNER), eq(7L), any(ReportTemplateDto.class))).thenReturn(saved(7L));

        // WHEN
        ResultActions result = mockMvc.perform(put(TEMPLATES_URL + "/7").principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(7));
    }

    @Test
    @DisplayName("PUT /templates/{id} answers 404 for a template that is not the caller's")
    void update_otherOwnersTemplate_returns404() throws Exception {
        // GIVEN
        when(reportTemplateService.update(eq(OWNER), eq(7L), any(ReportTemplateDto.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Template not found"));

        // WHEN
        ResultActions result = mockMvc.perform(put(TEMPLATES_URL + "/7").principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("An id that is not a number answers 400")
    void update_nonNumericId_returns400() throws Exception {
        // GIVEN: an id that is not a number

        // WHEN
        ResultActions result = mockMvc.perform(put(TEMPLATES_URL + "/abc").principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isBadRequest());
        verifyNoInteractions(reportTemplateService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "update", "delete", "updateFavorite"})
    @DisplayName("Template management admits GESTOR while retaining ADMIN and PROFESSOR")
    void management_permissionDeclaration_includesAllReportRoles(String methodName) {
        // GIVEN
        Method method = Arrays.stream(ReportTemplateController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(methodName)).findFirst().orElseThrow();

        // WHEN
        RequirePermission permission = method.getAnnotation(RequirePermission.class);

        // THEN
        assertEquals(List.of("ADMIN", "PROFESSOR", "GESTOR"), List.of(permission.legacyRoles()));
        assertEquals("updateFavorite".equals(methodName) ? BackofficePermissions.REPORTS_READ
                : BackofficePermissions.REPORTS_WRITE, permission.value());
        assertTrue(method.getAnnotation(Operation.class)
                .description().contains("`GESTOR`"));
    }

    // -------------------------------------------------------------- delete

    @Test
    @DisplayName("DELETE /templates/{id} answers 204 and deletes for the caller")
    void delete_ownTemplate_returns204() throws Exception {
        // GIVEN: an own template

        // WHEN
        ResultActions result = mockMvc.perform(delete(TEMPLATES_URL + "/7").principal(caller));

        // THEN
        result.andExpect(status().isNoContent());
        verify(reportTemplateService).delete(OWNER, 7L);
    }

    @Test
    @DisplayName("DELETE /templates/{id} answers 404 for a template that is not the caller's")
    void delete_otherOwnersTemplate_returns404() throws Exception {
        // GIVEN
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Template not found"))
                .when(reportTemplateService).delete(anyString(), anyLong());

        // WHEN
        ResultActions result = mockMvc.perform(delete(TEMPLATES_URL + "/7").principal(caller));

        // THEN
        result.andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ favorite

    @Test
    @DisplayName("PATCH /templates/{id}/favorite answers 200 with the updated template")
    void setFavorite_ownTemplate_returns200() throws Exception {
        // GIVEN
        ReportTemplateDto favorite = saved(7L);
        favorite.setFavorite(true);
        when(reportTemplateService.updateFavorite(OWNER, 7L, true)).thenReturn(favorite);

        // WHEN
        ResultActions result = mockMvc.perform(patch(TEMPLATES_URL + "/7/favorite").principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content("{\"favorite\": true}")
                .accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk()).andExpect(jsonPath("$.favorite").value(true))
                .andExpect(jsonPath("$.course_id").value("C-1"))
                .andExpect(jsonPath("$.config.group_by").isArray());
    }

    @Test
    @DisplayName("PATCH /templates/{id}/favorite answers 400 without the favorite flag")
    void setFavorite_missingFlag_returns400() throws Exception {
        // GIVEN: a body without the flag

        // WHEN
        ResultActions result = mockMvc.perform(patch(TEMPLATES_URL + "/7/favorite").principal(caller)
                .contentType(MediaType.APPLICATION_JSON).content("{}").accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isBadRequest());
        verifyNoInteractions(reportTemplateService);
    }
}
