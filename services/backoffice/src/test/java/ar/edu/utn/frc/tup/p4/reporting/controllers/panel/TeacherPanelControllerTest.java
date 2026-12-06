package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.TeacherPanelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class TeacherPanelControllerTest {

    private static final String COURSE_ID = "CS-101";

    @Mock
    private TeacherPanelService teacherPanelService;

    private TeacherPanelController teacherPanelController;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        teacherPanelController = new TeacherPanelController(teacherPanelService);
        mockMvc = MockMvcBuilders
                .standaloneSetup(teacherPanelController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher returns 200 and matches OpenAPI schema")
    void getTeacherPanel_returns200() throws Exception {
        StudentActivitySummaryDto student = StudentActivitySummaryDto.builder()
                .studentId("std-1")
                .courseId(COURSE_ID)
                .attempts(5)
                .passed(4)
                .failed(1)
                .riskLevel(RiskLevel.GREEN)
                .build();

        TeacherPanelResponseDto responseDto = TeacherPanelResponseDto.builder()
                .courseId(COURSE_ID)
                .students(List.of(student))
                .riskDistribution(Map.of(RiskLevel.GREEN, 1L, RiskLevel.YELLOW, 0L, RiskLevel.RED, 0L))
                .courseApprovalRate(new BigDecimal("80.00"))
                .build();

        when(teacherPanelService.getTeacherPanel(COURSE_ID)).thenReturn(responseDto);

        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", COURSE_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.students[0].student_id").value("std-1"))
                .andExpect(jsonPath("$.students[0].risk_level").value("GREEN"))
                .andExpect(jsonPath("$.risk_distribution.GREEN").value(1))
                .andExpect(jsonPath("$.course_approval_rate").value(80.00));

        verify(teacherPanelService).getTeacherPanel(COURSE_ID);
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher with blank courseId returns 400")
    void getTeacherPanel_blankCourseId_returns400() throws Exception {
        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", "   ")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher when course not found returns 404")
    void getTeacherPanel_courseNotFound_returns404() throws Exception {
        when(teacherPanelService.getTeacherPanel(COURSE_ID))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found: " + COURSE_ID));

        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", COURSE_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher when access denied returns 403")
    void getTeacherPanel_accessDenied_returns403() throws Exception {
        when(teacherPanelService.getTeacherPanel(COURSE_ID))
                .thenThrow(new AccessDeniedException("Teacher scope resolver is not configured; access denied"));

        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", COURSE_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    @DisplayName("getTeacherPanel with a null courseId throws IllegalArgumentException")
    void getTeacherPanel_nullCourseId_throwsIllegalArgumentException() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> teacherPanelController.getTeacherPanel(null));
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher with no attempts serializes a null rate")
    void getTeacherPanel_nullApprovalRate_serializesNull() throws Exception {
        // GIVEN
        TeacherPanelResponseDto responseDto = TeacherPanelResponseDto.builder()
                .courseId(COURSE_ID)
                .students(List.of())
                .riskDistribution(Map.of(RiskLevel.GREEN, 0L, RiskLevel.YELLOW, 0L, RiskLevel.RED, 0L))
                .courseApprovalRate(null)
                .build();
        when(teacherPanelService.getTeacherPanel(COURSE_ID)).thenReturn(responseDto);

        // WHEN / THEN
        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", COURSE_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_approval_rate").value(nullValue()))
                .andExpect(jsonPath("$.students").isEmpty());
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher maps an unexpected error to 500")
    void getTeacherPanel_unexpectedError_returns500() throws Exception {
        // GIVEN
        when(teacherPanelService.getTeacherPanel(COURSE_ID))
                .thenThrow(new RuntimeException("boom"));

        // WHEN / THEN
        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", COURSE_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500));
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher writes the cohort lives config in snake_case")
    void getTeacherPanel_livesConfig_serializesSnakeCaseObject() throws Exception {
        // GIVEN
        TeacherPanelResponseDto responseDto = TeacherPanelResponseDto.builder()
                .courseId(COURSE_ID)
                .livesConfig(CohortLivesConfigDto.builder()
                        .initialLives(3).maxLives(5).source(LivesConfigSource.GLOBAL).build())
                .build();
        when(teacherPanelService.getTeacherPanel(COURSE_ID)).thenReturn(responseDto);

        // WHEN / THEN
        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", COURSE_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lives_config.initial_lives").value(3))
                .andExpect(jsonPath("$.lives_config.max_lives").value(5))
                .andExpect(jsonPath("$.lives_config.source").value("GLOBAL"))
                .andExpect(jsonPath("$.livesConfig").doesNotExist())
                .andExpect(jsonPath("$.lives_config.maxLives").doesNotExist());
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/courses/{courseId}/teacher writes the lives of each student in snake_case")
    void getTeacherPanel_studentLives_serializesSnakeCaseAndNullWithoutData() throws Exception {
        // GIVEN
        StudentActivitySummaryDto withLives = StudentActivitySummaryDto.builder()
                .studentId("std-1").courseId(COURSE_ID).livesExhausted(0).currentLives(5).build();
        StudentActivitySummaryDto withoutLives = StudentActivitySummaryDto.builder()
                .studentId("std-2").courseId(COURSE_ID).livesExhausted(2).build();
        TeacherPanelResponseDto responseDto = TeacherPanelResponseDto.builder()
                .courseId(COURSE_ID)
                .students(List.of(withLives, withoutLives))
                .build();
        when(teacherPanelService.getTeacherPanel(COURSE_ID)).thenReturn(responseDto);

        // WHEN / THEN
        mockMvc.perform(get("/api/backoffice/reports/courses/{courseId}/teacher", COURSE_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students[0].current_lives").value(5))
                .andExpect(jsonPath("$.students[0].lives_exhausted").value(0))
                .andExpect(jsonPath("$.students[0].currentLives").doesNotExist())
                .andExpect(jsonPath("$.students[0].reserved_lives").doesNotExist())
                .andExpect(jsonPath("$.students[1].current_lives").value(nullValue()))
                .andExpect(jsonPath("$.students[1].lives_exhausted").value(2));
    }
}
