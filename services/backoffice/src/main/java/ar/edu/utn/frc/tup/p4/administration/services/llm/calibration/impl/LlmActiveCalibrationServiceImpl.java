package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.ActiveModelCalibrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.CalibrationRunSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.CalibrationToleranceDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmActiveCalibrationService;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Implementation of {@link LlmActiveCalibrationService}. It picks the run to
 * show and reads PAR-14; the verdict stays the state T07 decided.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmActiveCalibrationServiceImpl implements LlmActiveCalibrationService {

    /** Registry key of the calibration tolerance. */
    static final String TOLERANCE_KEY = "PAR-14";

    /** Message of the 502 of an active model without its deployment id. */
    static final String UNREADABLE_MODEL_MESSAGE =
            "The LLM service (T07) answered an active evaluator model without id";

    /** Message of the 500 of a PAR-14 that is missing or malformed. */
    static final String UNREADABLE_TOLERANCE_MESSAGE =
            "The calibration tolerance (PAR-14) has no readable average and dimension";

    /** Deployment id of the active model in T07. */
    private static final String MODEL_DEPLOYMENT_ID = "id";

    /** Deployment a run was executed against. */
    private static final String RUN_DEPLOYMENT_ID = "model_deployment_id";

    /** Outbound client to the calibration endpoints of T07. */
    private final LlmCalibrationClient client;

    /** Global parameters registry, owner of PAR-14. */
    private final GlobalParameterService parameterService;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<ActiveModelCalibrationDto> getActiveModelCalibration() {
        // No active model is a valid state: neither runs nor PAR-14 are read.
        return client.findActiveEvaluatorModel().map(active -> calibrationOf(active));
    }

    /**
     * Builds the calibration status of the active model.
     *
     * @param active the active model as T07 sent it
     * @return its most recent run, if any, next to PAR-14
     */
    private ActiveModelCalibrationDto calibrationOf(Map<String, Object> active) {
        String deploymentId = text(active.get(MODEL_DEPLOYMENT_ID));
        if (deploymentId == null) {
            throw new LlmCalibrationException(HttpStatus.BAD_GATEWAY, UNREADABLE_MODEL_MESSAGE);
        }
        return ActiveModelCalibrationDto.builder()
                .modelId(text(active.get("model_id")))
                .run(latestRunOf(deploymentId, client.findRuns()))
                .tolerance(currentTolerance())
                .build();
    }

    /**
     * Picks the first run of the deployment: T07 lists the newest first, so
     * it is its most recent one, whatever its state.
     *
     * @param deploymentId deployment id of the active model
     * @param runs runs as T07 sent them, newest first
     * @return the summary of that run, or null when the model never ran
     */
    private static CalibrationRunSummaryDto latestRunOf(String deploymentId, List<Map<String, Object>> runs) {
        for (Map<String, Object> run : runs) {
            if (deploymentId.equalsIgnoreCase(text(run.get(RUN_DEPLOYMENT_ID)))) {
                return toSummary(run);
            }
        }
        return null;
    }

    /**
     * Maps a run of T07, leaving null every field it did not send.
     *
     * @param run the run as T07 sent it
     * @return the summary of the run
     */
    private static CalibrationRunSummaryDto toSummary(Map<String, Object> run) {
        String runId = text(run.get("id"));
        return CalibrationRunSummaryDto.builder()
                .runId(runId != null ? runId : text(run.get("run_id")))
                .state(text(run.get("state")))
                .maeFinal(decimal(run.get("mae_final")))
                .maxIndividualError(decimal(run.get("max_individual_error")))
                .finishedAt(text(run.get("finished_at")))
                .build();
    }

    /**
     * Reads the PAR-14 in force. It is seeded, so a missing or malformed
     * value is a fault of this service, never an empty tolerance.
     *
     * @return the tolerance with its average and dimension
     */
    private CalibrationToleranceDto currentTolerance() {
        ParameterResponseDto parameter;
        try {
            parameter = parameterService.findByKey(TOLERANCE_KEY);
        } catch (ParameterNotFoundException missing) {
            log.error("{} is not in the parameters registry", TOLERANCE_KEY);
            throw new LlmCalibrationException(HttpStatus.INTERNAL_SERVER_ERROR,
                    UNREADABLE_TOLERANCE_MESSAGE, missing);
        }
        Map<?, ?> fields = Map.of();
        if (parameter != null && parameter.getValue() instanceof Map<?, ?> object) {
            fields = object;
        }
        BigDecimal average = decimal(fields.get("average"));
        BigDecimal dimension = decimal(fields.get("dimension"));
        if (average == null || dimension == null) {
            log.error("{} has an unreadable value", TOLERANCE_KEY);
            throw new LlmCalibrationException(HttpStatus.INTERNAL_SERVER_ERROR, UNREADABLE_TOLERANCE_MESSAGE);
        }
        return CalibrationToleranceDto.builder().average(average).dimension(dimension).build();
    }

    /**
     * Reads a field as text.
     *
     * @param value the field as it was sent
     * @return its text, or null when it is missing or blank
     */
    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * Reads a number that may arrive as any numeric type or as text.
     *
     * @param value the field as it was sent
     * @return the number, or null when it is missing or not a number
     */
    private static BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal exact) {
            return exact;
        }
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException notANumber) {
            log.warn("Ignored a calibration value that is not a number");
            return null;
        }
    }
}
