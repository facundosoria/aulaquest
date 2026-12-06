package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformTeacherPanelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class PlatformTeacherPanelControllerTest {

    @Mock
    private PlatformTeacherPanelService platformTeacherPanelService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PlatformTeacherPanelController(platformTeacherPanelService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/backoffice/reports/platform/teacher returns 200 with the panel of every course in snake_case")
    void getPlatformTeacherPanel_returns200WithEveryCourse() throws Exception {
        // GIVEN
        StudentActivitySummaryDto first = StudentActivitySummaryDto.builder()
                .courseId("C-1").studentId("S-1").riskLevel(RiskLevel.RED).build();
        StudentActivitySummaryDto second = StudentActivitySummaryDto.builder()
                .courseId("C-2").studentId("S-1").riskLevel(RiskLevel.GREEN).build();
        TeacherPanelResponseDto panel = TeacherPanelResponseDto.builder()
                .students(List.of(first, second))
                .riskDistribution(Map.of(RiskLevel.GREEN, 1L, RiskLevel.YELLOW, 0L, RiskLevel.RED, 1L))
                .courseApprovalRate(new BigDecimal("60.00"))
                .build();
        when(platformTeacherPanelService.getPlatformPanel()).thenReturn(panel);

        // WHEN / THEN
        mockMvc.perform(get("/api/backoffice/reports/platform/teacher").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.course_id").value(nullValue()))
                .andExpect(jsonPath("$.lives_config").value(nullValue()))
                .andExpect(jsonPath("$.students.length()").value(2))
                .andExpect(jsonPath("$.students[0].course_id").value("C-1"))
                .andExpect(jsonPath("$.students[1].course_id").value("C-2"))
                .andExpect(jsonPath("$.risk_distribution.RED").value(1))
                .andExpect(jsonPath("$.course_approval_rate").value(60.00));
        verify(platformTeacherPanelService).getPlatformPanel();
    }

    @Test
    @DisplayName("GET /api/reports/platform/teacher answers through the alias path too")
    void getPlatformTeacherPanel_aliasPath_returns200() throws Exception {
        // GIVEN
        when(platformTeacherPanelService.getPlatformPanel()).thenReturn(TeacherPanelResponseDto.builder().build());

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/platform/teacher").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students.length()").value(0));
    }
}
