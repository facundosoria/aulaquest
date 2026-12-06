package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Default fallback implementation of {@link LlmCalibrationClient}, registered only
 * while no M2M client to T07 exists. Unlike the model client, its reads do not
 * answer empty: an empty answer would claim that T07 has no profile or no runs,
 * when the truth is that nobody asked T07. Every operation fails with 503 so
 * the screen says so.
 */
@Slf4j
@NoArgsConstructor
public class DefaultLlmCalibrationClient implements LlmCalibrationClient {

    /** Dependency parameter map for T07 upstream service. */
    private static final Map<String, Object> DEPENDENCY_PARAMS = Map.of("dependency", "T07_LLM");

    /** Actionable message returned when the fallback client is asked for the profile. */
    static final String NOT_CONFIGURED_MESSAGE =
            "The LLM service (T07) client is not configured; the calibration profile cannot be read";

    /** Actionable message returned when the fallback client is asked for the runs. */
    static final String RUNS_NOT_CONFIGURED_MESSAGE =
            "The LLM service (T07) client is not configured; the calibration runs cannot be read or started";

    /** Actionable message of the fallback client for the active model. */
    static final String MODEL_NOT_CONFIGURED_MESSAGE =
            "The LLM service (T07) client is not configured; the active evaluator model cannot be read";

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Map<String, Object>> findActiveEvaluatorModel() {
        log.warn("findActiveEvaluatorModel rejected: no LLM service client configured");
        throw new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE,
                BackofficeErrorCode.BACKOFFICE_LLM_NOT_CONFIGURED, DEPENDENCY_PARAMS, MODEL_NOT_CONFIGURED_MESSAGE);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Map<String, Object>> findInstitutionalProfile() {
        log.warn("findInstitutionalProfile rejected: no LLM service client configured");
        throw new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE,
                BackofficeErrorCode.BACKOFFICE_LLM_NOT_CONFIGURED, DEPENDENCY_PARAMS, NOT_CONFIGURED_MESSAGE);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Map<String, Object>> findRuns() {
        log.warn("findRuns rejected: no LLM service client configured");
        throw new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE,
                BackofficeErrorCode.BACKOFFICE_LLM_NOT_CONFIGURED, DEPENDENCY_PARAMS, RUNS_NOT_CONFIGURED_MESSAGE);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public RunsPage findRunsPage(int limit, long offset) {
        log.warn("findRunsPage rejected: no LLM service client configured");
        throw new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE,
                BackofficeErrorCode.BACKOFFICE_LLM_NOT_CONFIGURED, DEPENDENCY_PARAMS, RUNS_NOT_CONFIGURED_MESSAGE);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> startRun(String idempotencyKey) {
        log.warn("startRun rejected: no LLM service client configured");
        throw new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE,
                BackofficeErrorCode.BACKOFFICE_LLM_NOT_CONFIGURED, DEPENDENCY_PARAMS, RUNS_NOT_CONFIGURED_MESSAGE);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> findRun(UUID runId) {
        log.warn("findRun rejected: no LLM service client configured");
        throw new LlmCalibrationException(HttpStatus.SERVICE_UNAVAILABLE, RUNS_NOT_CONFIGURED_MESSAGE);
    }
}
