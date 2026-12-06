package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AnchorSummary;

import java.time.LocalDate;

/**
 * A per-day anchor status on the wire (CON-502).
 *
 * @param day the day
 * @param status VERIFIED, MISMATCH or UNANCHORED
 */
public record AnchorResponse(LocalDate day, String status) {

    /**
     * Maps the domain anchor to the wire response.
     * @param anchor the domain anchor
     * @return the wire response
     */
    public static AnchorResponse from(AnchorSummary anchor) {
        return new AnchorResponse(anchor.day(), anchor.status());
    }
}
