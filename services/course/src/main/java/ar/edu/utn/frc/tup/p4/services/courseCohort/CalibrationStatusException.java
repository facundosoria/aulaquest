package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.server.ResponseStatusException;

/**
 * A business failure about the calibration of a cohort. It carries the stable
 * code the client branches on when LLM Evaluation cannot confirm the state.
 */
public final class CalibrationStatusException extends ResponseStatusException {

    /** Serialization id required by the exception hierarchy. */
    private static final long serialVersionUID = 1L;

    /** Code returned when LLM Evaluation could not confirm the calibration. */
    public static final String CALIBRATION_UNVERIFIABLE = "CALIBRATION_UNVERIFIABLE";

    /** Default detail for an unreachable LLM Evaluation. */
    public static final String UNVERIFIABLE_DETAIL =
            "No se pudo verificar la calibración con el servicio de IA. "
                    + "El uso de IA no se habilitó.";

    /** Stable machine-readable code of this failure. */
    private final String code;

    private CalibrationStatusException(HttpStatusCode status, String failureCode,
                                       String reason, Throwable cause) {
        super(status, reason, cause);
        this.code = failureCode;
    }

    /**
     * Builds the 503 raised when the active calibration could not be verified.
     *
     * @param cause failure that prevented the verification
     * @return the service unavailable exception
     */
    public static CalibrationStatusException unverifiable(Throwable cause) {
        return new CalibrationStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, CALIBRATION_UNVERIFIABLE, UNVERIFIABLE_DETAIL, cause);
    }

    /**
     * Returns the stable code of this failure.
     *
     * @return CALIBRATION_UNVERIFIABLE
     */
    public String getCode() {
        return code;
    }
}
