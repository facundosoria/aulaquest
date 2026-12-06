package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Public representation of an opened attempt.
 * @param attemptId attempt identifier
 * @param challengeId challenge identifier
 * @param challengeVersionId bound challenge version
 * @param courseId course context identifier
 * @param attemptNumber sequential attempt number
 * @param status STARTED or PROVISIONING while an asynchronous practical workspace is pending
 * @param startedAt server start timestamp, null while provisioning
 * @param expiresAt effective academic deadline, null when unlimited
 * @param reservedItems items Accounting reserved for the attempt (issue #407); empty when it reserved none
 *     or while a practical workspace is still being prepared
 * @param provisioningPhase truthful pending/active phase of an asynchronous practical opening, or
 *     null for synchronous openings and legacy rows
 */
// PMD.CommentSize conflicts with the per-field javadoc Checkstyle requires:
// this record has nine components and each one needs its own @param.
@SuppressWarnings("PMD.CommentSize")
public record AttemptResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("challenge_version_id")
        UUID challengeVersionId,
        @JsonProperty("course_id")
        UUID courseId,
        @JsonProperty("attempt_number")
        Integer attemptNumber,
        AttemptStatus status,
        @JsonProperty("started_at")
        LocalDateTime startedAt,
        @JsonProperty("expires_at")
        LocalDateTime expiresAt,
        @JsonProperty("reserved_items")
        List<ReservedItemResponse> reservedItems,

        @JsonProperty("provisioning_phase")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AttemptProvisioningPhase provisioningPhase) {
}
