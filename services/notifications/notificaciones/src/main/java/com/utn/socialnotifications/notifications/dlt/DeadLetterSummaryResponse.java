package com.utn.socialnotifications.notifications.dlt;

/**
 * Aggregated summary of dead letter events for observability and health monitoring.
 *
 * @param totalEvents total count of dead letter records observed.
 * @param fatalCount count of fatal unrecoverable poison pills.
 * @param transientCount count of transient retry-exhausted failures.
 * @param reprocessedCount count of records that have been replayed.
 */
public record DeadLetterSummaryResponse(
        long totalEvents,
        long fatalCount,
        long transientCount,
        long reprocessedCount
) {
}
