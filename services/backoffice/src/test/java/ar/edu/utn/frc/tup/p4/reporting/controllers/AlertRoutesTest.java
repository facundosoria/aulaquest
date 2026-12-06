package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertEvaluatorService;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Detects overlapping mappings without starting a database. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class AlertRoutesTest {

    @Mock
    private AlertEvaluatorService evaluator;
    @Mock
    private AlertHistoryService history;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AlertController(evaluator),
                new AlertHistoryController(history)).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts", "/api/reports/alerts"})
    void historyPage_bothPrefixes_routesToHistory(final String prefix) throws Exception {
        // GIVEN
        final AlertPageDto<AlertResponseDto> response = new AlertPageDto<>(List.of(), 1, 6, 13);
        when(history.alerts(any(AlertPageQueryDto.class))).thenReturn(response);

        // WHEN / THEN
        mvc.perform(get(prefix + "/page?page=1&size=6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.total_elements").value(13));
        verify(history).alerts(any(AlertPageQueryDto.class));
        verifyNoInteractions(evaluator);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts", "/api/reports/alerts"})
    void scopedPage_bothPrefixes_routesToEvaluator(final String prefix) throws Exception {
        // GIVEN
        final PageRequest page = PageRequest.of(0, 10);
        when(evaluator.getAlertsPage(null, null, page))
                .thenReturn(new AlertPageDto<>(List.of(), 0, 10, 0));

        // WHEN / THEN
        mvc.perform(get(prefix + "/paged?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.total_elements").value(0));
        verify(evaluator).getAlertsPage(null, null, page);
        verifyNoInteractions(history);
    }
}
