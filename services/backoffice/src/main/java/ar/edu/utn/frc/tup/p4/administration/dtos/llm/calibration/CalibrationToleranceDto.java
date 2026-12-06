package ar.edu.utn.frc.tup.p4.administration.dtos.llm.calibration;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * PAR-14 tolerance of the Golden Set calibration, in 0-100 points.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CalibrationToleranceDto {

    /** Largest mean error accepted. */
    private BigDecimal average;

    /** Largest error accepted for a single case. */
    private BigDecimal dimension;
}
