package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Authoritative per-attempt life outcome snapshot returned by Accounting's private read endpoint.
 *
 * @param courseId course context of the attempt
 * @param studentId student who owns the attempt
 * @param attemptId attempt identifier
 * @param settlementStatus settlement status (NOT_SETTLED, SETTLED, ADJUSTED, ABORTED, REVERSED, UNKNOWN)
 * @param closureType closure type recorded by Accounting
 * @param reversed whether the settlement was reversed
 * @param outcomeVersion monotonic version of the Accounting life outcome
 * @param resultRevision Accounting revision number (starting at 0 for initial settlement)
 * @param correlationId outbox event identifier correlated with the latest Accounting transition
 * @param initialCorrelationId outbox event identifier of the initial closure settlement
 * @param initialLifeDelta signed life delta applied on initial settlement
 * @param initialLifeReason reason recorded on initial settlement
 * @param lastLifeDelta signed incremental life delta of the latest transition
 * @param netLifeDelta signed net life delta currently attributable to the attempt
 * @param lifeReason reason for the current net life outcome
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record AccountingLifeOutcomeResponse(
        @JsonProperty("course_id")
        UUID courseId,
        @JsonProperty("student_id")
        UUID studentId,
        @JsonProperty("attempt_id")
        UUID attemptId,
        @JsonProperty("settlement_status")
        String settlementStatus,
        @JsonProperty("closure_type")
        String closureType,
        Boolean reversed,
        @JsonProperty("outcome_version")
        Integer outcomeVersion,
        @JsonProperty("result_revision")
        Integer resultRevision,
        @JsonProperty("correlation_id")
        UUID correlationId,
        @JsonProperty("initial_correlation_id")
        UUID initialCorrelationId,
        @JsonProperty("initial_life_delta")
        Integer initialLifeDelta,
        @JsonProperty("initial_life_reason")
        String initialLifeReason,
        @JsonProperty("last_life_delta")
        Integer lastLifeDelta,
        @JsonProperty("net_life_delta")
        Integer netLifeDelta,
        @JsonProperty("life_reason")
        String lifeReason) {
}
