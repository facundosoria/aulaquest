package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The fallback client answers while no M2M client to T07 exists. It never
 * claims there is no profile, because that would be a fake answer: it says T07
 * is not available, so the screen can show exactly that. The same holds for the
 * calibration runs.
 */
@Tag("unit")
@DisplayName("DefaultLlmCalibrationClient")
class DefaultLlmCalibrationClientTest {

    private final DefaultLlmCalibrationClient client = new DefaultLlmCalibrationClient();

    @Test
    @DisplayName("Reading the profile fails with 503: an empty answer would claim there is none")
    void findInstitutionalProfile_noClientConfigured_throws503() {
        // GIVEN the fallback client

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                client::findInstitutionalProfile);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals(DefaultLlmCalibrationClient.NOT_CONFIGURED_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("Listing the runs fails with 503: an empty list would claim there are none")
    void findRuns_noClientConfigured_throws503() {
        // GIVEN the fallback client

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, client::findRuns);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals(DefaultLlmCalibrationClient.RUNS_NOT_CONFIGURED_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("Listing a page of runs fails with 503: an empty page would claim there are none")
    void findRunsPage_noClientConfigured_throws503() {
        // GIVEN the fallback client

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findRunsPage(10, 0));

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals(DefaultLlmCalibrationClient.RUNS_NOT_CONFIGURED_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("Starting a run fails with 503: nothing was started in T07")
    void startRun_noClientConfigured_throws503() {
        // GIVEN the fallback client
        Executable starting = () -> client.startRun("key-1");

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, starting);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals(DefaultLlmCalibrationClient.RUNS_NOT_CONFIGURED_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("Reading a run fails with 503, not with a 404 nobody checked")
    void findRun_noClientConfigured_throws503() {
        // GIVEN the fallback client
        Executable reading = () -> client.findRun(UUID.randomUUID());

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class, reading);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals(DefaultLlmCalibrationClient.RUNS_NOT_CONFIGURED_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("Reading the active model fails with 503: empty would claim there is none")
    void findActiveEvaluatorModel_noClientConfigured_throws503() {
        // GIVEN the fallback client

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                client::findActiveEvaluatorModel);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals(DefaultLlmCalibrationClient.MODEL_NOT_CONFIGURED_MESSAGE, exception.getReason());
    }
}
