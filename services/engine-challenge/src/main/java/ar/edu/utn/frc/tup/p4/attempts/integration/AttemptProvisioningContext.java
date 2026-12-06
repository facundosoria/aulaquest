package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Stable attempt identity and context passed to external opening systems.
 * @param attemptId persisted Motor attempt identifier
 * @param organizationId persisted organization of the attempt
 * @param challengeId challenge definition identifier
 * @param studentId authenticated student identifier
 * @param courseId course context identifier
 * @param category persisted attempt category
 * @param challengeType owning content service
 * @param lifeAtStake true when this is the student's last allowed attempt and a life will be
 *     settled on closure; false when retries remain or no life is at stake
 * @param deadline attempt expiration instant, or null if unlimited
 * @param itemReservationPolicy item selection rules from the pinned challenge version
 * @param onTimeLimit effective time-limit action of the pinned version (SUBMIT, MARK_LATE or
 *     CLOSE), or null when the attempt is unlimited; the same value is sent on opening and in
 *     {@code ATTEMPT_EXPIRED}
 * @param isExam the decided exam flag: true only for an exam attempt
 * @param llmAllowed effective AI permission: the node decision when it froze one, otherwise the
 *     pinned challenge version, always vetoed by the course cohort
 * @param gradingMode who grades the attempts of the pinned version, or null when unknown
 * @param publicationId opaque Tema 05 publication the attempt was opened against, or null when none applied
 * @param aiRoles AI roles the node granted, or null when the challenge evaluator stays
 * @param courseSectionId course section frozen on the attempt when it opened, or null when unreported
 * @param aiPolicy effective AI assistance level frozen for the attempt, or null when not computed
 * @param attemptMode PRACTICE or ASSESSMENT, or null when not computed
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptProvisioningContext(
        UUID attemptId,
        UUID organizationId,
        UUID challengeId,
        UUID studentId,
        UUID courseId,
        ChallengeCategory category,
        ChallengeType challengeType,
        boolean lifeAtStake,
        Instant deadline,
        ItemReservationPolicy itemReservationPolicy,
        TimeLimitAction onTimeLimit,
        Boolean isExam,
        boolean llmAllowed,
        GradingMode gradingMode,
        String publicationId,
        List<String> aiRoles,
        UUID courseSectionId,
        AiPolicy aiPolicy,
        AttemptMode attemptMode) {
}
