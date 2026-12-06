package ar.edu.utn.frc.tup.p4.dtos.accounting;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Subset of Accounting's {@code equip-summary} answer Mercado reads before a
 * life purchase (US-6268 T01): {@code GET
 * /api/accounting/courses/{courseId}/accounts/{studentId}/equip-summary}.
 * Every other field of the answer is ignored. Accepts both the camelCase
 * names Accounting documents and their snake_case spelling.
 *
 * @param currentLives lives the student currently has in the course; the
 *                     gateway client rejects a missing or negative value
 * @param reservedLives lives held by pending {@code life_holds}, a subset of
 *                      {@code currentLives}, so the cap uses only
 *                      {@code currentLives}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AccountingEquipSummaryDto(
        @JsonProperty("current_lives") @JsonAlias("currentLives") Integer currentLives,
        @JsonProperty("reserved_lives") @JsonAlias("reservedLives") Integer reservedLives
) {
}
