package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient.RunsPage;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The service has no rules of its own: the calibration profile and the runs
 * belong to T07, so it only hands the client's answer on, errors included.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LlmCalibrationServiceImpl")
class LlmCalibrationServiceImplTest {

    @Mock
    private LlmCalibrationClient client;

    @InjectMocks
    private LlmCalibrationServiceImpl service;

    @Test
    @DisplayName("The profile of T07 is returned untouched")
    void getInstitutionalProfile_clientAnswers_returnsTheSameProfile() {
        // GIVEN
        Map<String, Object> profile = Map.of("goldenSetVersionId", "g-1");
        when(client.findInstitutionalProfile()).thenReturn(Optional.of(profile));

        // WHEN
        Optional<Map<String, Object>> found = service.getInstitutionalProfile();

        // THEN
        assertTrue(found.isPresent());
        assertSame(profile, found.get());
    }

    @Test
    @DisplayName("No profile in T07 is an empty answer, not an error")
    void getInstitutionalProfile_noProfile_returnsEmpty() {
        // GIVEN
        when(client.findInstitutionalProfile()).thenReturn(Optional.empty());

        // WHEN
        Optional<Map<String, Object>> found = service.getInstitutionalProfile();

        // THEN
        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("A failure of T07 reaches the caller with its own status")
    void getInstitutionalProfile_clientFails_propagatesTheException() {
        // GIVEN
        when(client.findInstitutionalProfile())
                .thenThrow(new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE, "T07 is down"));

        // WHEN
        Executable reading = service::getInstitutionalProfile;

        // THEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, reading);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    /** The runs "r-from"... up to "r-(to-1)", as T07 would send one page. */
    private static List<Map<String, Object>> runs(int from, int to) {
        return IntStream.range(from, to).<Map<String, Object>>mapToObj(i -> Map.of("run_id", "r-" + i)).toList();
    }

    @Test
    @DisplayName("Without page or size T07 is asked for the first ten runs and the page keeps its real totals")
    void getRuns_noPageNorSize_asksT07ForTheFirstTen() {
        // GIVEN
        when(client.findRunsPage(10, 0)).thenReturn(new RunsPage(runs(0, 10), 12));

        // WHEN
        PageDto<Map<String, Object>> found = service.getRuns(PageQueryDto.builder().build());

        // THEN
        assertEquals(10, found.getContent().size());
        assertEquals("r-0", found.getContent().get(0).get("run_id"));
        assertEquals("r-9", found.getContent().get(9).get("run_id"));
        assertEquals(0, found.getPage());
        assertEquals(10, found.getSize());
        assertEquals(12, found.getTotalElements());
        assertEquals(2, found.getTotalPages());
    }

    @Test
    @DisplayName("The requested page and size become the limit and offset asked to T07, keeping its order")
    void getRuns_pageAndSize_asksT07ForThatSlice() {
        // GIVEN
        when(client.findRunsPage(5, 5)).thenReturn(new RunsPage(runs(5, 10), 12));

        // WHEN
        PageDto<Map<String, Object>> found = service.getRuns(PageQueryDto.builder().page(1).size(5).build());

        // THEN
        assertEquals(List.of("r-5", "r-6", "r-7", "r-8", "r-9"),
                found.getContent().stream().map(run -> run.get("run_id")).toList());
        assertEquals(1, found.getPage());
        assertEquals(5, found.getSize());
        assertEquals(12, found.getTotalElements());
        assertEquals(3, found.getTotalPages());
        verify(client).findRunsPage(5, 5);
    }

    @Test
    @DisplayName("A page past the end has no content but keeps the real totals")
    void getRuns_pagePastTheEnd_returnsEmptyContentWithTotals() {
        // GIVEN
        when(client.findRunsPage(10, 50)).thenReturn(new RunsPage(List.of(), 12));

        // WHEN
        PageDto<Map<String, Object>> found = service.getRuns(PageQueryDto.builder().page(5).build());

        // THEN
        assertTrue(found.getContent().isEmpty());
        assertEquals(5, found.getPage());
        assertEquals(12, found.getTotalElements());
        assertEquals(2, found.getTotalPages());
    }

    @Test
    @DisplayName("Without runs in T07 the page is empty with no pages")
    void getRuns_noRuns_returnsEmptyPage() {
        // GIVEN
        when(client.findRunsPage(10, 0)).thenReturn(new RunsPage(List.of(), 0));

        // WHEN
        PageDto<Map<String, Object>> found = service.getRuns(PageQueryDto.builder().build());

        // THEN
        assertTrue(found.getContent().isEmpty());
        assertEquals(0, found.getTotalElements());
        assertEquals(0, found.getTotalPages());
    }

    @Test
    @DisplayName("Starting a run hands the Idempotency-Key on and returns the answer of T07 untouched")
    void startRun_clientAnswers_returnsTheSameAnswer() {
        // GIVEN
        Map<String, Object> accepted = Map.of("run_id", "r-1");
        when(client.startRun("key-1")).thenReturn(accepted);

        // WHEN
        Map<String, Object> started = service.startRun("key-1");

        // THEN
        assertSame(accepted, started);
    }

    @Test
    @DisplayName("Starting a run without an Idempotency-Key invents none")
    void startRun_noIdempotencyKey_passesNullOn() {
        // GIVEN
        Map<String, Object> accepted = Map.of();
        when(client.startRun(null)).thenReturn(accepted);

        // WHEN
        Map<String, Object> started = service.startRun(null);

        // THEN
        assertSame(accepted, started);
    }

    @Test
    @DisplayName("The detail of a run is returned untouched")
    void getRun_clientAnswers_returnsTheSameRun() {
        // GIVEN
        UUID runId = UUID.randomUUID();
        Map<String, Object> run = Map.of("run_id", runId.toString());
        when(client.findRun(runId)).thenReturn(run);

        // WHEN
        Map<String, Object> found = service.getRun(runId);

        // THEN
        assertSame(run, found);
    }

    @Test
    @DisplayName("A run T07 does not know reaches the caller as its 404")
    void getRun_clientFails_propagatesTheException() {
        // GIVEN
        UUID runId = UUID.randomUUID();
        when(client.findRun(runId)).thenThrow(new LlmCalibrationException(HttpStatus.NOT_FOUND, "Run not found"));

        // WHEN
        Executable reading = () -> service.getRun(runId);

        // THEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, reading);
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }
}
