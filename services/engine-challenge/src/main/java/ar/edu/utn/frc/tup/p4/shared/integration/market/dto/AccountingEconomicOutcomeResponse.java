package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Authoritative per-attempt economic outcome snapshot returned by Accounting's private read endpoint.
 *
 * @param studentId student who owns the attempt
 * @param courseId course context of the attempt
 * @param attemptId attempt identifier
 * @param settlementStatus settlement status (NOT_SETTLED, SETTLED, RECTIFIED, ABORTED, REVERSED, UNKNOWN)
 * @param closureType closure type recorded by Accounting
 * @param reversed whether the settlement was reversed
 * @param outcomeVersion monotonic version of the Accounting economic outcome
 * @param resultRevision Accounting revision number (starting at 0 for initial settlement)
 * @param correlationId outbox event identifier correlated with the latest Accounting transition
 * @param initialCorrelationId outbox event identifier of the initial closure settlement
 * @param attemptEffect lives, coins and items breakdown attributable to the attempt
 * @param accountNow current state of the student's account in the course
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record AccountingEconomicOutcomeResponse(
        @JsonProperty("student_id")
        UUID studentId,

        @JsonProperty("course_id")
        UUID courseId,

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

        @JsonProperty("attempt_effect")
        AccountingAttemptEffect attemptEffect,

        @JsonProperty("account_now")
        AccountingAccountNow accountNow) {
}
