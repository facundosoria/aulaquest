package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.MetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportMetricCatalogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the metric catalog (US-15). The roles (@PreAuthorize) are
 * covered by the authorization matrix, so here only the shape is checked.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class ReportMetricControllerTest {

    private static final String METRICS_URL = "/api/backoffice/reports/metrics";

    @Mock
    private ReportMetricCatalogService reportMetricCatalogService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ReportMetricController(reportMetricCatalogService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /reports/metrics answers 200 with each metric, its source and its availability")
    void listMetrics_catalog_returns200WithSourceAndAvailability() throws Exception {
        // GIVEN
        when(reportMetricCatalogService.listMetrics()).thenReturn(List.of(
                ReportMetricInfoDto.builder().metric(ReportMetric.APPROVAL_RATE).sourceTeam("T03")
                        .availability(MetricAvailability.AVAILABLE).build(),
                ReportMetricInfoDto.builder().metric(ReportMetric.XP_EARNED).sourceTeam("T03")
                        .availability(MetricAvailability.NOT_PROVIDED).note("The source does not supply the data").build()));

        // WHEN
        ResultActions result = mockMvc.perform(get(METRICS_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].metric").value("APPROVAL_RATE"))
                .andExpect(jsonPath("$[0].source_team").value("T03"))
                .andExpect(jsonPath("$[0].availability").value("AVAILABLE"))
                .andExpect(jsonPath("$[0].note").value(nullValue()))
                .andExpect(jsonPath("$[1].availability").value("NOT_PROVIDED"))
                .andExpect(jsonPath("$[1].note").value("The source does not supply the data"));
        verify(reportMetricCatalogService).listMetrics();
    }

    @Test
    @DisplayName("The alias /api/reports serves the same catalog")
    void listMetrics_aliasPath_returns200() throws Exception {
        // GIVEN
        when(reportMetricCatalogService.listMetrics()).thenReturn(List.of());

        // WHEN
        ResultActions result = mockMvc.perform(get("/api/reports/metrics").accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }
}
