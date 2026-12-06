package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Life effect block returned inside Accounting's economic outcome snapshot.
 *
 * @param status block status (CONFIRMED, PENDING, UNKNOWN)
 * @param netLifeDelta signed net life delta attributable to the attempt
 * @param lifeReason reason for the current net life outcome
 * @param initialLifeDelta signed life delta applied on initial settlement
 * @param initialLifeReason reason recorded on initial settlement
 * @param lastLifeDelta signed incremental life delta of the latest transition
 */
@SuppressWarnings("PMD.CommentSize")
public record AccountingLivesEffect(
        String status,

        @JsonProperty("net_life_delta")
        Integer netLifeDelta,

        @JsonProperty("life_reason")
        String lifeReason,

        @JsonProperty("initial_life_delta")
        Integer initialLifeDelta,

        @JsonProperty("initial_life_reason")
        String initialLifeReason,

        @JsonProperty("last_life_delta")
        Integer lastLifeDelta) {
}
