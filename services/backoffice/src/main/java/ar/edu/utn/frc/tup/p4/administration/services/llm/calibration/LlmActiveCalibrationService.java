package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration.ActiveModelCalibrationDto;

import java.util.Optional;

/**
 * Use case of the calibration indicator of the active evaluator model (HU07):
 * joins what T07 reports with the PAR-14 tolerance of the Backoffice.
 */
public interface LlmActiveCalibrationService {

    /**
     * Returns the most recent calibration run of the active evaluator model
     * and the PAR-14 tolerance in force. The verdict is the state of T07.
     *
     * @return the calibration status, its run null when the active model
     *         never ran a calibration; empty when T07 has no active model.
     */
    Optional<ActiveModelCalibrationDto> getActiveModelCalibration();
}
