package ar.edu.utn.frc.tup.p4.assessment.regrade.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;

import java.util.List;

/**
 * The re-corrections of an attempt, the newest first.
 *
 * @param regrades the re-corrections
 */
public record RegradeListResponse(List<RegradeResponse> regrades) {

    /**
     * Maps the stored re-corrections to the answer.
     * @param regrades the re-corrections, newest first
     * @return the answer
     */
    public static RegradeListResponse from(List<AttemptRegrade> regrades) {
        return new RegradeListResponse(regrades.stream().map(RegradeResponse::from).toList());
    }
}
