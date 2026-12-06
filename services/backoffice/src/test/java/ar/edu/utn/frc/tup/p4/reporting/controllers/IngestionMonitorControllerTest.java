package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDetailDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionConnectionState;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionDisabledReason;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStage;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHistoryQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPeriodQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionSourceOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionSourceStatus;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionMonitorQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests the HTTP mapping of IngestionMonitorController: paths, query
 * parameters and the snake_case names the front reads. Roles are covered in
 * IngestionMonitorControllerSecurityTest.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class IngestionMonitorControllerTest {

    private static final OffsetDateTime AT = OffsetDateTime.parse("2026-10-28T10:00:00Z");

    @Mock
    private IngestionMonitorQuery ingestionMonitorQuery;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new IngestionMonitorController(ingestionMonitorQuery)).build();
    }

    @Test
    @DisplayName("GET /ingestion/overview binds the period and writes summary and sources in snake_case")
    void overview_bindsPeriodAndWritesSnakeCase() throws Exception {
        // GIVEN
        when(ingestionMonitorQuery.overview(any())).thenReturn(IngestionOverviewDto.builder()
                .from(AT.minusHours(1)).to(AT).sourcesTotal(1).sourcesDisabled(1).eventsProcessed(0)
                .errorRate(null)
                .sources(List.of(IngestionSourceOverviewDto.builder()
                        .sourceTeam("T07").topic("llm.events").enabled(false)
                        .disabledReason(IngestionDisabledReason.FLAG_OFF)
                        .status(IngestionSourceStatus.DISABLED)
                        .connection(IngestionConnectionState.NO_LISTENER)
                        .deadLetteredWithoutDetail(0).build()))
                .build());

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/ingestion/overview")
                        .param("from", "2026-10-28T09:00:00Z").param("to", "2026-10-28T10:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sources_total").value(1))
                .andExpect(jsonPath("$.sources_disabled").value(1))
                .andExpect(jsonPath("$.error_rate").isEmpty())
                .andExpect(jsonPath("$.sources[0].source_team").value("T07"))
                .andExpect(jsonPath("$.sources[0].disabled_reason").value("FLAG_OFF"))
                .andExpect(jsonPath("$.sources[0].connection").value("NO_LISTENER"))
                .andExpect(jsonPath("$.sources[0].dead_lettered_without_detail").value(0))
                .andExpect(jsonPath("$.sourcesTotal").doesNotExist());
        ArgumentCaptor<IngestionPeriodQueryDto> query = ArgumentCaptor.forClass(IngestionPeriodQueryDto.class);
        verify(ingestionMonitorQuery).overview(query.capture());
        assertEquals(AT.minusHours(1).toInstant(), query.getValue().getFrom().toInstant());
        assertEquals(AT.toInstant(), query.getValue().getTo().toInstant());
    }

    @Test
    @DisplayName("GET /ingestion/failures binds the camelCase filters and writes a page in snake_case")
    void failures_bindsFiltersAndWritesPage() throws Exception {
        // GIVEN
        when(ingestionMonitorQuery.failures(any())).thenReturn(new IngestionPageDto<>(List.of(
                IngestionFailureDto.builder().sourceTeam("T03").eventId("evt-1")
                        .reasonCode(IngestionFailureReason.INVALID_PAYLOAD).stage(IngestionFailureStage.PAYLOAD)
                        .status(IngestionFailureStatus.FAILED).failedAt(AT).deadLettered(true).attempts(1).build()),
                0, 20, 1, 1));

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/ingestion/failures")
                        .param("sourceTeam", "T03").param("status", "FAILED").param("stage", "PAYLOAD")
                        .param("eventType", "CHALLENGE_COMPLETED").param("q", "evt").param("size", "20")
                        .param("searchSourceTeams", "T03", "T05").param("searchEventTypes", "COURSE_CREATED")
                        .param("searchReasons", "MALFORMED_ENVELOPE").param("all", "true")
                        .param("sort", "reasonCode").param("order", "ASC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].source_team").value("T03"))
                .andExpect(jsonPath("$.content[0].reason_code").value("INVALID_PAYLOAD"))
                .andExpect(jsonPath("$.content[0].dead_lettered").value(true))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
        ArgumentCaptor<IngestionFailureQueryDto> query = ArgumentCaptor.forClass(IngestionFailureQueryDto.class);
        verify(ingestionMonitorQuery).failures(query.capture());
        assertEquals("T03", query.getValue().getSourceTeam());
        assertEquals(IngestionFailureStatus.FAILED, query.getValue().getStatus());
        assertEquals(IngestionFailureStage.PAYLOAD, query.getValue().getStage());
        assertEquals("CHALLENGE_COMPLETED", query.getValue().getEventType());
        assertEquals("evt", query.getValue().getQ());
        assertEquals(List.of("T03", "T05"), query.getValue().getSearchSourceTeams());
        assertEquals(List.of("COURSE_CREATED"), query.getValue().getSearchEventTypes());
        assertEquals(List.of(IngestionFailureReason.MALFORMED_ENVELOPE), query.getValue().getSearchReasons());
        assertTrue(query.getValue().isAll());
        assertEquals("reasonCode", query.getValue().getSort());
        assertEquals(Sort.Direction.ASC, query.getValue().getOrder());
    }

    @Test
    @DisplayName("GET /ingestion/failures rejects a sort column the list does not have")
    void failures_unknownSortColumn_isBadRequest() throws Exception {
        // WHEN / THEN: an identifier is never a sort key either
        mockMvc.perform(get("/api/reports/ingestion/failures").param("sort", "eventId"))
                .andExpect(status().isBadRequest());
        verify(ingestionMonitorQuery, never()).failures(any());
    }

    @Test
    @DisplayName("GET /ingestion/history binds the order and the page")
    void history_bindsOrderAndPage() throws Exception {
        // GIVEN
        when(ingestionMonitorQuery.history(any())).thenReturn(new IngestionPageDto<>(List.of(), 3, 10, 0, 0));

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/ingestion/history")
                        .param("order", "ASC").param("page", "3").param("size", "10").param("all", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page").value(3));
        ArgumentCaptor<IngestionHistoryQueryDto> query = ArgumentCaptor.forClass(IngestionHistoryQueryDto.class);
        verify(ingestionMonitorQuery).history(query.capture());
        assertEquals(Sort.Direction.ASC, query.getValue().getOrder());
        assertEquals(3, query.getValue().getPage());
        assertEquals(10, query.getValue().getSize());
        assertTrue(query.getValue().isAll());
    }

    @Test
    @DisplayName("GET /ingestion/history/{id} returns the event with its failures")
    void event_returnsEventAndFailures() throws Exception {
        // GIVEN
        UUID id = UUID.randomUUID();
        when(ingestionMonitorQuery.event(id)).thenReturn(IngestedEventDetailDto.builder()
                .event(IngestedEventDto.builder().id(id).eventId("evt-1").sourceTeam("T03").build())
                .failures(List.of(IngestionFailureDto.builder().eventId("evt-1")
                        .status(IngestionFailureStatus.RECOVERED).recoveredAt(AT).build()))
                .build());

        // WHEN / THEN
        mockMvc.perform(get("/api/reports/ingestion/history/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.event.id").value(id.toString()))
                .andExpect(jsonPath("$.event.event_id").value("evt-1"))
                .andExpect(jsonPath("$.failures[0].status").value("RECOVERED"))
                .andExpect(jsonPath("$.failures[0].recovered_at").exists());
    }
}
