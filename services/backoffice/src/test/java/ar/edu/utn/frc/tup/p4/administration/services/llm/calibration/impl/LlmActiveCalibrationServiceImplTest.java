package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.ActiveModelCalibrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.CalibrationRunSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The service picks the most recent run of the active model, relays the state
 * of T07 as the verdict and reads PAR-14. Fields T07 omits stay null.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LlmActiveCalibrationServiceImpl")
class LlmActiveCalibrationServiceImplTest {

    /** Deployment id of the active model. */
    private static final String ACTIVE_ID = "7c9e6679-7425-40de-944b-e07fc1f90ae7";

    /** Deployment id of another model. */
    private static final String OTHER_ID = "11111111-2222-4333-8444-555555555555";

    @Mock
    private LlmCalibrationClient client;

    @Mock
    private GlobalParameterService parameterService;

    @InjectMocks
    private LlmActiveCalibrationServiceImpl service;

    /** PAR-14 values that cannot be read as a tolerance. */
    static Stream<Arguments> unreadableTolerances() {
        return Stream.of(
                Arguments.of("not an object", 5),
                Arguments.of("no dimension", Map.of("average", 5)),
                Arguments.of("no average", Map.of("dimension", 10)),
                Arguments.of("not a number", Map.of("average", "five", "dimension", 10)));
    }

    @Test
    @DisplayName("The run of the active model is summarized next to PAR-14")
    void getActiveModelCalibration_activeModelWithRun_returnsRunAndTolerance() {
        // GIVEN
        givenActiveModel();
        givenTolerance(Map.of("average", 5, "dimension", 10));
        when(client.findRuns()).thenReturn(List.of(run("r-1", ACTIVE_ID, "PASSED", Map.of(
                "mae_final", new BigDecimal("3.2500"), "max_individual_error", 8,
                "finished_at", "2026-10-05T12:00:00Z"))));

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN the model id is the name of the model, not the deployment id
        assertEquals("claude-sonnet", calibration.getModelId());
        CalibrationRunSummaryDto summary = calibration.getRun();
        assertEquals("r-1", summary.getRunId());
        assertEquals("PASSED", summary.getState());
        assertEquals(0, new BigDecimal("3.25").compareTo(summary.getMaeFinal()));
        assertEquals(0, new BigDecimal("8").compareTo(summary.getMaxIndividualError()));
        assertEquals("2026-10-05T12:00:00Z", summary.getFinishedAt());
        assertEquals(0, new BigDecimal("5").compareTo(calibration.getTolerance().getAverage()));
        assertEquals(0, new BigDecimal("10").compareTo(calibration.getTolerance().getDimension()));
    }

    @Test
    @DisplayName("Among several runs the first of the active model wins")
    void getActiveModelCalibration_severalRuns_picksTheMostRecentOfTheActiveModel() {
        // GIVEN the newest run belongs to another model
        givenActiveModel();
        givenTolerance(Map.of("average", 5, "dimension", 10));
        when(client.findRuns()).thenReturn(List.of(
                run("r-other", OTHER_ID, "PASSED", Map.of()),
                run("r-new", ACTIVE_ID.toUpperCase(), "RUNNING", Map.of()),
                run("r-old", ACTIVE_ID, "PASSED", Map.of("mae_final", 1.5))));

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN the id comparison ignores the letter case of the UUID
        assertEquals("r-new", calibration.getRun().getRunId());
        assertEquals("RUNNING", calibration.getRun().getState());
        assertNull(calibration.getRun().getMaeFinal());
    }

    @Test
    @DisplayName("No runs at all leaves the run null")
    void getActiveModelCalibration_noRuns_returnsNullRun() {
        // GIVEN
        givenActiveModel();
        givenTolerance(Map.of("average", 5, "dimension", 10));
        when(client.findRuns()).thenReturn(List.of());

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN
        assertNull(calibration.getRun());
        assertNotNull(calibration.getTolerance());
    }

    @Test
    @DisplayName("Runs of other models or without deployment leave the run null")
    void getActiveModelCalibration_noRunOfTheActiveModel_returnsNullRun() {
        // GIVEN
        givenActiveModel();
        givenTolerance(Map.of("average", 5, "dimension", 10));
        when(client.findRuns()).thenReturn(List.of(
                run("r-other", OTHER_ID, "PASSED", Map.of()),
                Map.of("id", "r-orphan", "state", "PASSED")));

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN
        assertNull(calibration.getRun());
    }

    @Test
    @DisplayName("Without an active model the answer is empty and nothing else is read")
    void getActiveModelCalibration_noActiveModel_returnsEmpty() {
        // GIVEN
        when(client.findActiveEvaluatorModel()).thenReturn(Optional.empty());

        // WHEN
        Optional<ActiveModelCalibrationDto> calibration = service.getActiveModelCalibration();

        // THEN
        assertTrue(calibration.isEmpty());
        verify(client, never()).findRuns();
        verifyNoInteractions(parameterService);
    }

    @Test
    @DisplayName("A 404 of T07 for the active model is passed on, not read as empty")
    void getActiveModelCalibration_t07Answers404_propagatesIt() {
        // GIVEN
        when(client.findActiveEvaluatorModel())
                .thenThrow(new LlmCalibrationException(HttpStatus.NOT_FOUND, "Route not found"));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> service.getActiveModelCalibration());

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(client, never()).findRuns();
    }

    @Test
    @DisplayName("An active model without id cannot be matched: 502")
    void getActiveModelCalibration_activeModelWithoutId_throws502() {
        // GIVEN
        when(client.findActiveEvaluatorModel()).thenReturn(Optional.of(Map.of("model_id", "claude-sonnet")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> service.getActiveModelCalibration());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertEquals(LlmActiveCalibrationServiceImpl.UNREADABLE_MODEL_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("EXPIRED is relayed as T07 sent it, with its measures")
    void getActiveModelCalibration_expiredRun_relaysTheState() {
        // GIVEN a run that passed and then expired
        givenActiveModel();
        givenTolerance(Map.of("average", 5, "dimension", 10));
        when(client.findRuns()).thenReturn(List.of(run("r-1", ACTIVE_ID, "EXPIRED", Map.of(
                "mae_final", 2.5, "max_individual_error", 6, "expiration_reason", "GOLDEN_SET_CHANGED"))));

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN
        assertEquals("EXPIRED", calibration.getRun().getState());
        assertEquals(0, new BigDecimal("2.5").compareTo(calibration.getRun().getMaeFinal()));
    }

    @Test
    @DisplayName("A technical FAILED has no measures and stays FAILED")
    void getActiveModelCalibration_technicalFailure_returnsFailedWithoutMeasures() {
        // GIVEN a run that failed with a failure code and no mae_final
        givenActiveModel();
        givenTolerance(Map.of("average", 5, "dimension", 10));
        when(client.findRuns()).thenReturn(List.of(run("r-1", ACTIVE_ID, "FAILED", Map.of(
                "failure_code", "PROVIDER_TIMEOUT", "finished_at", "2026-10-05T12:00:00Z"))));

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN
        assertEquals("FAILED", calibration.getRun().getState());
        assertNull(calibration.getRun().getMaeFinal());
        assertNull(calibration.getRun().getMaxIndividualError());
        assertEquals("2026-10-05T12:00:00Z", calibration.getRun().getFinishedAt());
    }

    @Test
    @DisplayName("Missing fields stay null instead of breaking the answer")
    void getActiveModelCalibration_missingFields_leavesThemNull() {
        // GIVEN an active model without name and a run with only its deployment
        when(client.findActiveEvaluatorModel()).thenReturn(Optional.of(Map.of("id", ACTIVE_ID)));
        givenTolerance(Map.of("average", 5, "dimension", 10));
        when(client.findRuns()).thenReturn(List.of(Map.of("model_deployment_id", ACTIVE_ID)));

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN
        assertNull(calibration.getModelId());
        assertNotNull(calibration.getRun());
        assertNull(calibration.getRun().getRunId());
        assertNull(calibration.getRun().getState());
        assertNull(calibration.getRun().getMaeFinal());
        assertNull(calibration.getRun().getMaxIndividualError());
        assertNull(calibration.getRun().getFinishedAt());
    }

    @Test
    @DisplayName("Numbers are read as number or text; garbage and blanks become null")
    void getActiveModelCalibration_looseNumberTypes_parsesWhatIsANumber() {
        // GIVEN measures sent as text and a run id under its alternative key
        givenActiveModel();
        givenTolerance(Map.of("average", "5.5", "dimension", 10.0));
        Map<String, Object> run = new HashMap<>();
        run.put("run_id", "r-alt");
        run.put("model_deployment_id", ACTIVE_ID);
        run.put("state", " PASSED ");
        run.put("mae_final", " 3.25 ");
        run.put("max_individual_error", "n/a");
        run.put("finished_at", "  ");
        when(client.findRuns()).thenReturn(List.of(run));

        // WHEN
        ActiveModelCalibrationDto calibration = service.getActiveModelCalibration().orElseThrow();

        // THEN
        assertEquals("r-alt", calibration.getRun().getRunId());
        assertEquals("PASSED", calibration.getRun().getState());
        assertEquals(0, new BigDecimal("3.25").compareTo(calibration.getRun().getMaeFinal()));
        assertNull(calibration.getRun().getMaxIndividualError());
        assertNull(calibration.getRun().getFinishedAt());
        assertEquals(0, new BigDecimal("5.5").compareTo(calibration.getTolerance().getAverage()));
        assertEquals(0, new BigDecimal("10").compareTo(calibration.getTolerance().getDimension()));
    }

    @Test
    @DisplayName("A failure of T07 while listing the runs is passed on")
    void getActiveModelCalibration_runsUnavailable_propagatesTheError() {
        // GIVEN
        givenActiveModel();
        when(client.findRuns())
                .thenThrow(new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE, "T07 is unavailable"));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> service.getActiveModelCalibration());

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("PAR-14 missing from the registry is a 500 with a clear message")
    void getActiveModelCalibration_toleranceNotInRegistry_throws500() {
        // GIVEN
        givenActiveModel();
        when(client.findRuns()).thenReturn(List.of());
        when(parameterService.findByKey("PAR-14")).thenThrow(new ParameterNotFoundException("PAR-14"));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> service.getActiveModelCalibration());

        // THEN
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, exception.getStatusCode());
        assertEquals(LlmActiveCalibrationServiceImpl.UNREADABLE_TOLERANCE_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("A null PAR-14 is a 500, never an empty tolerance")
    void getActiveModelCalibration_toleranceIsNull_throws500() {
        // GIVEN the registry answers nothing for PAR-14
        givenActiveModel();
        when(client.findRuns()).thenReturn(List.of());
        when(parameterService.findByKey("PAR-14")).thenReturn(null);

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> service.getActiveModelCalibration());

        // THEN
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, exception.getStatusCode());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unreadableTolerances")
    @DisplayName("A malformed PAR-14 is a 500, never an empty tolerance")
    void getActiveModelCalibration_malformedTolerance_throws500(String scenario, Object value) {
        // GIVEN
        givenActiveModel();
        when(client.findRuns()).thenReturn(List.of());
        givenTolerance(value);

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> service.getActiveModelCalibration());

        // THEN
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, exception.getStatusCode(), scenario);
        assertEquals(LlmActiveCalibrationServiceImpl.UNREADABLE_TOLERANCE_MESSAGE, exception.getReason());
    }

    private void givenActiveModel() {
        when(client.findActiveEvaluatorModel()).thenReturn(Optional.of(Map.of(
                "id", ACTIVE_ID, "model_id", "claude-sonnet", "state", "ACTIVE")));
    }

    private void givenTolerance(Object value) {
        when(parameterService.findByKey("PAR-14")).thenReturn(
                ParameterResponseDto.builder().key("PAR-14").value(value).build());
    }

    private static Map<String, Object> run(String id, String deploymentId, String state,
                                           Map<String, Object> extra) {
        Map<String, Object> run = new HashMap<>(extra);
        run.put("id", id);
        run.put("model_deployment_id", deploymentId);
        run.put("state", state);
        return run;
    }
}
