package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionScope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHealthStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestedEventQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.junit.jupiter.api.Tag;

/**
 * Tests the HTTP mapping of IngestionReportController: paths, parameters and
 * the JSON field names the frontend reads. Roles are covered in
 * IngestionReportControllerSecurityTest.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class IngestionReportControllerTest {

    @Mock
    private IngestionStatsQuery ingestionStatsQuery;

    @Mock
    private IngestedEventQuery ingestedEventQuery;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new IngestionReportController(ingestionStatsQuery, ingestedEventQuery))
                .build();
    }

    @Test
    @DisplayName("GET /health/freshness returns a plain array with the fields the front reads")
    void findFreshness_returnsPlainArrayWithFrontendFields() throws Exception {
        // GIVEN
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(SourceIngestionStatsDto.builder()
                .sourceTeam("T02").eventsProcessed(0).duplicatesDiscarded(0).deadLettered(0)
                .stale(true).minutesSinceLastEvent(null).thresholdMinutes(15).build()));

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/health/freshness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source_team").value("T02"))
                .andExpect(jsonPath("$[0].events_processed").value(0))
                .andExpect(jsonPath("$[0].duplicates_discarded").value(0))
                .andExpect(jsonPath("$[0].dead_lettered").value(0))
                .andExpect(jsonPath("$[0].stale").value(true))
                .andExpect(jsonPath("$[0].threshold_minutes").value(15));
    }

    @Test
    @DisplayName("GET /health/freshness writes the health fields in snake_case")
    void findFreshness_healthFields_areWrittenInSnakeCase() throws Exception {
        // GIVEN
        when(ingestionStatsQuery.findAllSourceStats()).thenReturn(List.of(SourceIngestionStatsDto.builder()
                .sourceTeam("T03").eventsProcessed(8).deadLettered(2).stale(false)
                .minutesSinceLastEvent(1L).thresholdMinutes(15).eventsLastHour(42)
                .errorRatio(new BigDecimal("0.2000")).healthStatus(IngestionHealthStatus.DEGRADED).build()));

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/health/freshness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].events_last_hour").value(42))
                .andExpect(content().string(containsString("\"error_ratio\":0.2000")))
                .andExpect(jsonPath("$[0].health_status").value("DEGRADED"))
                .andExpect(jsonPath("$[0].eventsLastHour").doesNotExist())
                .andExpect(jsonPath("$[0].errorRatio").doesNotExist())
                .andExpect(jsonPath("$[0].healthStatus").doesNotExist());
    }

    @Test
@DisplayName("GET /ingestion/events without parameters requests 50 events of all topics")
    void findLatestEvents_withoutParams_usesDefaults() throws Exception {
        // GIVEN
        when(ingestedEventQuery.findLatestEvents(null, 50, 0)).thenReturn(List.of(IngestedEventDto.builder()
                .eventId("evt-1").sourceTeam("T03").topic("challenges.events")
                .eventType("CHALLENGE_COMPLETED").producer("tema-03-desafios")
                .courseId("cur-1").scope(IngestionScope.COURSE).build()));

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/ingestion/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].event_id").value("evt-1"))
                .andExpect(jsonPath("$[0].source_team").value("T03"))
                .andExpect(jsonPath("$[0].topic").value("challenges.events"))
                .andExpect(jsonPath("$[0].event_type").value("CHALLENGE_COMPLETED"))
                .andExpect(jsonPath("$[0].producer").value("tema-03-desafios"))
                .andExpect(jsonPath("$[0].course_id").value("cur-1"))
                .andExpect(jsonPath("$[0].scope").value("COURSE"));
        verify(ingestedEventQuery).findLatestEvents(isNull(), eq(50), eq(0));
    }

    @Test
@DisplayName("GET /ingestion/events passes through the received topic, limit and page")
    void findLatestEvents_withParams_passesThem() throws Exception {
        // GIVEN
        when(ingestedEventQuery.findLatestEvents("T02", 10, 3)).thenReturn(List.of());

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/ingestion/events").param("sourceTeam", "T02").param("limit", "10")
                        .param("page", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        verify(ingestedEventQuery).findLatestEvents("T02", 10, 3);
    }
}
