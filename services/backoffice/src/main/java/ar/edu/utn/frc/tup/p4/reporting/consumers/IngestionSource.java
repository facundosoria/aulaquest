package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionDisabledReason;

/**
 * A source the reporting ingestion knows, enabled or not (ingestion monitor).
 *
 * @param sourceTeam team that publishes it, e.g. T03
 * @param topic topic it is read from
 * @param consumer logical name of its consumer in the idempotency registry
 * @param disabledReason why it is not ingested; null when it is enabled
 */
public record IngestionSource(String sourceTeam, String topic, String consumer,
        IngestionDisabledReason disabledReason) {

    /**
     * Tells whether the Backoffice ingests the source.
     *
     * @return true when no reason disables it
     */
    public boolean enabled() {
        return disabledReason == null;
    }

    // These sources share their topic with types the Backoffice must not keep
    // (a student transcript or code), and the DLT of the topic belongs to its
    // owner, so a record of theirs is never copied to it.
    /**
     * Tells whether the source only stores some event types of a shared topic.
     *
     * @return true for T07 (llm.events) and T05 (practice, on challenges.events)
     */
    public boolean typeFiltered() {
        return LlmEventConsumer.SOURCE_TEAM.equals(sourceTeam)
                || PracticeChallengeIngestor.SOURCE_TEAM.equals(sourceTeam);
    }
}
