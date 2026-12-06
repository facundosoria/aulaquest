package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationConfirmationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationRejectionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;

/**
 * Facts recorded after an attempt closed, attached to its history item.
 *
 * @param rejection accounting rejection, or {@code null}
 * @param confirmation accounting settlement confirmation, or {@code null}
 * @param reversal staff-requested reversal, or {@code null}
 * @param rectification revision the current result comes from, or {@code null}
 */
record AttemptOutcomes(
        AttemptLiquidationRejectionResponse rejection,
        AttemptLiquidationConfirmationResponse confirmation,
        AttemptReversalDetailResponse reversal,
        AttemptRectificationSummaryResponse rectification) {
    /** Views that do not read post-closure facts. */
    static final AttemptOutcomes NONE = new AttemptOutcomes(null, null, null, null);
}
