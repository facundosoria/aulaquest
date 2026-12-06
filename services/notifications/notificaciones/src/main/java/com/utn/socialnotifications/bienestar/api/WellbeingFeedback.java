package com.utn.socialnotifications.bienestar.api;

import java.util.List;

/**
 * Praises and suggestions of one stored result, in component order.
 *
 * @param loQueEstaBien metrics at or above the configured cut.
 * @param aMejorar metrics below the configured cut.
 */
public record WellbeingFeedback(
        List<WellbeingFeedbackItem> loQueEstaBien,
        List<WellbeingFeedbackItem> aMejorar) {
}
