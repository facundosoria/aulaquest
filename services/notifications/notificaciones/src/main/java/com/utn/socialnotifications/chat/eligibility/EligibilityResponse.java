package com.utn.socialnotifications.chat.eligibility;

import java.util.UUID;

/**
 * Whether two students may open a private chat.
 *
 * @param eligible true when they share at least one active cohort.
 * @param sharedActiveCourseId smallest shared active cohort, or null.
 */
public record EligibilityResponse(boolean eligible, UUID sharedActiveCourseId) {
}
