package ar.edu.utn.frc.tup.p4.reporting.controllers.kpi;

import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CourseKpiPageRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiService;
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
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the CSAT KPIs (HU13). The role rules (@PreAuthorize) are
 * covered by the authorization matrix and the scope by the service, so here
 * only the shape of each response and the error mapping are checked.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class CsatKpiControllerTest {

    private static final String COURSE_ID = "C-1";

    private static final String COURSE_URL = "/api/backoffice/reports/courses/{courseId}/kpis";

    private static final String PLATFORM_URL = "/api/backoffice/reports/platform";

    private static final String PLATFORM_COURSES_URL = "/api/backoffice/reports/platform/courses/query";

    @Mock
    private CsatKpiService csatKpiService;

    private CsatKpiController csatKpiController;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        csatKpiController = new CsatKpiController(csatKpiService);
        mockMvc = MockMvcBuilders
                .standaloneSetup(csatKpiController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static CsatKpiDto visibleKpi(String courseId) {
        return CsatKpiDto.builder()
                .courseId(courseId)
                .distribution(Map.of(1, 1L, 2, 0L, 3, 1L, 4, 3L, 5, 5L))
                .responses(10L)
                .abstentions(2L)
                .satisfiedPct(new BigDecimal("80.0"))
                .detractorPct(new BigDecimal("10.0"))
                .build();
    }

    @Test
    @DisplayName("GET /courses/{courseId}/kpis answers 200 with the values of the course")
    void getCourseKpis_visibleValues_returns200WithTheFrozenShape() throws Exception {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(visibleKpi(COURSE_ID));

        // WHEN
        final ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.responses").value(10))
                .andExpect(jsonPath("$.abstentions").value(2))
                .andExpect(jsonPath("$.distribution['5']").value(5))
                .andExpect(jsonPath("$.satisfied_pct").value(80.0))
                .andExpect(jsonPath("$.detractor_pct").value(10.0))
                .andExpect(jsonPath("$.insufficient_sample").value(false))
                .andExpect(jsonPath("$.available_after_course_close").value(false));
        verify(csatKpiService).getCourseKpis(COURSE_ID);
    }

    @Test
    @DisplayName("Hidden values travel as null, and abstentions never as zero")
    void getCourseKpis_hiddenValues_serializesThemAsNullAndNotZero() throws Exception {
        // GIVEN
        final CsatKpiDto hidden = CsatKpiDto.builder()
                .courseId(COURSE_ID)
                .responses(3L)
                .insufficientSample(true)
                .build();
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(hidden);

        // WHEN
        final ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.responses").value(3))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()))
                .andExpect(jsonPath("$.detractor_pct").value(nullValue()))
                .andExpect(jsonPath("$.insufficient_sample").value(true))
                .andExpect(jsonPath("$.distribution").isEmpty());
    }

    @Test
    @DisplayName("GET /courses/{courseId}/kpis with a blank course id answers 400 and never calls the service")
    void getCourseKpis_blankCourseId_returns400() throws Exception {
        // GIVEN: a blank course identifier
        final String blankCourseId = "   ";

        // WHEN
        final ResultActions result = mockMvc.perform(get(COURSE_URL, blankCourseId).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(csatKpiService);
    }

    @Test
    @DisplayName("GET /courses/{courseId}/kpis answers 403 when the caller has no access to the course")
    void getCourseKpis_accessDenied_returns403() throws Exception {
        // GIVEN
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        final ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    @DisplayName("GET /platform answers 200 with the consolidated first and then the courses")
    void getPlatformKpis_severalEntries_returns200WithAnArray() throws Exception {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of(visibleKpi("ALL"), visibleKpi(COURSE_ID)));

        // WHEN
        final ResultActions result = mockMvc.perform(get(PLATFORM_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].course_id").value("ALL"))
                .andExpect(jsonPath("$[1].course_id").value(COURSE_ID));
        verify(csatKpiService).getPlatformKpis();
    }

    @Test
    @DisplayName("GET /platform answers 403 when the caller is not an ADMIN")
    void getPlatformKpis_accessDenied_returns403() throws Exception {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        final ResultActions result = mockMvc.perform(get(PLATFORM_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("getCourseKpis with a null course id throws IllegalArgumentException")
    void getCourseKpis_nullCourseId_throwsIllegalArgumentException() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> csatKpiController.getCourseKpis(null));
    }

    @Test
    @DisplayName("GET /courses/{courseId}/kpis hides the values while the survey is still open")
    void getCourseKpis_surveyStillOpen_returns200WithHiddenValues() throws Exception {
        // GIVEN
        final CsatKpiDto open = CsatKpiDto.builder()
                .courseId(COURSE_ID)
                .responses(10L)
                .availableAfterCourseClose(true)
                .build();
        when(csatKpiService.getCourseKpis(COURSE_ID)).thenReturn(open);

        // WHEN
        final ResultActions result = mockMvc.perform(get(COURSE_URL, COURSE_ID).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.responses").value(10))
                .andExpect(jsonPath("$.available_after_course_close").value(true))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()))
                .andExpect(jsonPath("$.distribution").isEmpty());
    }

    @Test
    @DisplayName("GET /platform with no data answers 200 with an empty array")
    void getPlatformKpis_emptyList_returns200EmptyArray() throws Exception {
        // GIVEN
        when(csatKpiService.getPlatformKpis()).thenReturn(List.of());

        // WHEN
        final ResultActions result = mockMvc.perform(get(PLATFORM_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        verify(csatKpiService).getPlatformKpis();
    }

    @Test
    @DisplayName("GET /platform/kpis answers 200 with the consolidated alone")
    void getPlatformConsolidated_visibleValues_returns200WithOneObject() throws Exception {
        // GIVEN
        when(csatKpiService.getPlatformConsolidated()).thenReturn(visibleKpi("ALL"));

        // WHEN
        final ResultActions result = mockMvc.perform(get(PLATFORM_URL + "/kpis").accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("ALL"))
                .andExpect(jsonPath("$.responses").value(10));
    }

    @Test
    @DisplayName("GET /platform/kpis answers 403 when the caller is not an ADMIN")
    void getPlatformConsolidated_accessDenied_returns403() throws Exception {
        // GIVEN
        when(csatKpiService.getPlatformConsolidated()).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        final ResultActions result = mockMvc.perform(get(PLATFORM_URL + "/kpis").accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isForbidden());
    }

    // ------------------------------------------------- page by course

    @Test
    @DisplayName("POST /platform/courses/query binds the body and answers 200 with one page in snake_case")
    void getPlatformCoursePage_validBody_returns200WithThePage() throws Exception {
        // GIVEN
        final ArgumentCaptor<CourseKpiPageRequestDto> captor = ArgumentCaptor.forClass(CourseKpiPageRequestDto.class);
        when(csatKpiService.getPlatformCoursePage(captor.capture()))
                .thenReturn(PageDto.of(List.of(visibleKpi(COURSE_ID)), 1, 10, 11L));
        final String body = "{\"course_ids\":[\"C-1\",\"C-2\"],\"status\":\"AVAILABLE\","
                + "\"sort\":\"satisfied_pct,desc\",\"page\":1,\"size\":10}";

        // WHEN
        final ResultActions result = mockMvc.perform(post(PLATFORM_COURSES_URL)
                .contentType(MediaType.APPLICATION_JSON).content(body).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.total_elements").value(11))
                .andExpect(jsonPath("$.page").value(1));
        final CourseKpiPageRequestDto request = captor.getValue();
        assertEquals(List.of("C-1", "C-2"), request.getCourseIds());
        assertEquals("AVAILABLE", request.getStatus());
        assertEquals("satisfied_pct,desc", request.getSort());
        assertEquals(1, request.resolvedPage());
        assertEquals(10, request.resolvedSize());
    }

    @Test
    @DisplayName("POST /platform/courses/query with an empty body pages every course from the first page")
    void getPlatformCoursePage_emptyBody_usesTheDefaults() throws Exception {
        // GIVEN
        final ArgumentCaptor<CourseKpiPageRequestDto> captor = ArgumentCaptor.forClass(CourseKpiPageRequestDto.class);
        when(csatKpiService.getPlatformCoursePage(captor.capture())).thenReturn(PageDto.of(List.of(), 0, 20, 0L));

        // WHEN
        final ResultActions result = mockMvc.perform(post(PLATFORM_COURSES_URL)
                .contentType(MediaType.APPLICATION_JSON).content("{}"));

        // THEN
        result.andExpect(status().isOk());
        assertNull(captor.getValue().getCourseIds());
        assertEquals(0, captor.getValue().resolvedPage());
        assertEquals(CourseKpiPageRequestDto.DEFAULT_SIZE, captor.getValue().resolvedSize());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"sort\":\"course_name\"}",
        "{\"sort\":\"responses,up\"}",
        "{\"status\":\"HIDDEN\"}",
        "{\"size\":101}",
        "{\"size\":0}",
        "{\"page\":-1}",
        "{\"course_ids\":[\" \"]}"
    })
    @DisplayName("POST /platform/courses/query answers 400 to an invalid body and never calls the service")
    void getPlatformCoursePage_invalidBody_returns400(final String body) throws Exception {
        // GIVEN / WHEN
        final ResultActions result = mockMvc.perform(post(PLATFORM_COURSES_URL)
                .contentType(MediaType.APPLICATION_JSON).content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(csatKpiService);
    }

    @Test
    @DisplayName("POST /platform/courses/query answers 400 to a course id longer than 64 characters")
    void getPlatformCoursePage_longCourseId_returns400() throws Exception {
        // GIVEN
        final String body = "{\"course_ids\":[\"" + "x".repeat(65) + "\"]}";

        // WHEN
        final ResultActions result = mockMvc.perform(post(PLATFORM_COURSES_URL)
                .contentType(MediaType.APPLICATION_JSON).content(body));

        // THEN
        result.andExpect(status().isBadRequest());
        verifyNoInteractions(csatKpiService);
    }

    @Test
    @DisplayName("POST /platform/courses/query answers 403 when the caller is not an ADMIN")
    void getPlatformCoursePage_accessDenied_returns403() throws Exception {
        // GIVEN
        when(csatKpiService.getPlatformCoursePage(any())).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        final ResultActions result = mockMvc.perform(post(PLATFORM_COURSES_URL)
                .contentType(MediaType.APPLICATION_JSON).content("{}"));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }
}
