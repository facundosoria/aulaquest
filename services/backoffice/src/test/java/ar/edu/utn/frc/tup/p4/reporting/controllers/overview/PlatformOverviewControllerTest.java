package ar.edu.utn.frc.tup.p4.reporting.controllers.overview;

import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.ActiveStudentsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.ApprovalRateDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.OpenAlertsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.OverviewStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.PlatformOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.RiskDistributionDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformOverviewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the platform overview (B3). The role rule (@PreAuthorize)
 * is covered by the authorization matrix and the values by the calculator,
 * so here only the snake_case shape and the error mapping are checked.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class PlatformOverviewControllerTest {

    private static final String OVERVIEW_URL = "/api/backoffice/reports/platform/overview";

    @Mock
    private PlatformOverviewService platformOverviewService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PlatformOverviewController(platformOverviewService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /platform/overview answers 200 with every block in snake_case")
    void getPlatformOverview_availableBlocks_returns200InSnakeCase() throws Exception {
        // GIVEN
        final PlatformOverviewDto overview = PlatformOverviewDto.builder()
                .riskDistribution(RiskDistributionDto.builder()
                        .status(OverviewStatus.AVAILABLE)
                        .enrollments(10L)
                        .levels(Map.of(RiskLevel.GREEN, 7L, RiskLevel.YELLOW, 2L, RiskLevel.RED, 1L))
                        .build())
                .activeStudents(ActiveStudentsDto.builder()
                        .status(OverviewStatus.AVAILABLE).students(9L).lastSevenDays(6L).lastThirtyDays(8L).build())
                .approvalRate(ApprovalRateDto.builder()
                        .status(OverviewStatus.AVAILABLE).pct(new BigDecimal("63.5")).resolvedChallenges(200L).build())
                .openAlerts(OpenAlertsDto.builder()
                        .status(OverviewStatus.AVAILABLE).total(3L)
                        .byIndicator(Map.of(AlertIndicator.FAILURE_RATE, 3L)).build())
                .build();
        when(platformOverviewService.getOverview()).thenReturn(overview);

        // WHEN
        final ResultActions result = mockMvc.perform(get(OVERVIEW_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.risk_distribution.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.risk_distribution.enrollments").value(10))
                .andExpect(jsonPath("$.risk_distribution.levels.GREEN").value(7))
                .andExpect(jsonPath("$.risk_distribution.levels.RED").value(1))
                .andExpect(jsonPath("$.active_students.students").value(9))
                .andExpect(jsonPath("$.active_students.last_seven_days").value(6))
                .andExpect(jsonPath("$.active_students.last_thirty_days").value(8))
                .andExpect(jsonPath("$.approval_rate.pct").value(63.5))
                .andExpect(jsonPath("$.approval_rate.resolved_challenges").value(200))
                .andExpect(jsonPath("$.open_alerts.total").value(3))
                .andExpect(jsonPath("$.open_alerts.by_indicator.FAILURE_RATE").value(3));
        verify(platformOverviewService).getOverview();
    }

    @Test
    @DisplayName("Hidden blocks travel with their status and null values, never zero")
    void getPlatformOverview_hiddenBlocks_serializesNullValues() throws Exception {
        // GIVEN
        final PlatformOverviewDto overview = PlatformOverviewDto.builder()
                .riskDistribution(RiskDistributionDto.builder().status(OverviewStatus.INSUFFICIENT_SAMPLE).build())
                .activeStudents(ActiveStudentsDto.builder().status(OverviewStatus.INSUFFICIENT_SAMPLE).build())
                .approvalRate(ApprovalRateDto.builder().status(OverviewStatus.NO_DATA).build())
                .openAlerts(OpenAlertsDto.builder().status(OverviewStatus.AVAILABLE).build())
                .build();
        when(platformOverviewService.getOverview()).thenReturn(overview);

        // WHEN
        final ResultActions result = mockMvc.perform(get(OVERVIEW_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.risk_distribution.status").value("INSUFFICIENT_SAMPLE"))
                .andExpect(jsonPath("$.risk_distribution.levels").value(nullValue()))
                .andExpect(jsonPath("$.active_students.last_seven_days").value(nullValue()))
                .andExpect(jsonPath("$.approval_rate.status").value("NO_DATA"))
                .andExpect(jsonPath("$.approval_rate.pct").value(nullValue()))
                .andExpect(jsonPath("$.open_alerts.total").value(0))
                .andExpect(jsonPath("$.open_alerts.by_indicator").isEmpty());
    }

    @Test
    @DisplayName("A caller the service denies gets 403 in the ErrorApi shape")
    void getPlatformOverview_deniedCaller_returns403() throws Exception {
        // GIVEN
        when(platformOverviewService.getOverview()).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        final ResultActions result = mockMvc.perform(get(OVERVIEW_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }
}
