package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.events.AttemptExpiredPayload;
import ar.edu.utn.frc.tup.p4.shared.events.AttemptStatusChangedPayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureBonus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosurePayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureResources;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureResult;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Assembles the stable event contract for academic and exceptional closures. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptClosureEventAssembler {
    /** Wire value for a passed academic verdict. */
    public static final String STATUS_APPROVED = "APPROVED";
    /** Wire value for a failed academic verdict. */
    public static final String STATUS_DISAPPROVE = "DISAPPROVE";

    /** Pure category resource rules shared with academic completion. */
    private final AttemptRewardRules rewardRules;
    /** Application clock defining the zone of persisted local timestamps. */
    private final Clock clock;

    /** Creates the closure event assembler.
     * @param rewardCalculations pure category resource rules
     * @param applicationClock application clock
     */
    public AttemptClosureEventAssembler(AttemptRewardRules rewardCalculations, Clock applicationClock) {
        rewardRules = rewardCalculations;
        clock = applicationClock;
    }

    /** Builds a completed event from a persisted academic result.
     * @param attempt completed attempt
     * @param version version pinned to the attempt
     * @param challenge challenge identity and type
     * @param result persisted correction result
     * @return completed closure event
     */
    public Event<ChallengeClosurePayload> completed(
            AttemptEntity attempt,
            ChallengeVersionEntity version,
            ChallengeEntity challenge,
            AttemptResultEntity result) {
        return completed(attempt, version, challenge, result, List.of());
    }

    /** Builds a completed event that also says which part of the totals came from bonuses.
     * @param attempt completed attempt
     * @param version version pinned to the attempt
     * @param challenge challenge identity and type
     * @param result persisted correction result
     * @param bonuses daily goal and streak bonuses already included in the attempt totals
     * @return completed closure event
     */
    public Event<ChallengeClosurePayload> completed(
            AttemptEntity attempt,
            ChallengeVersionEntity version,
            ChallengeEntity challenge,
            AttemptResultEntity result,
            List<ChallengeClosureBonus> bonuses) {
        AcademicResultStatus verdict = requireFinalVerdict(result.getStatus());
        ChallengeCategory category = ClosureEventMappings.categoryOf(attempt);
        Instant occurredAt = resolveOccurredAt(attempt);

        List<ItemEffect> itemEffects = ItemEffect.fromCommaSeparated(attempt.getItemEffects());
        // An exam never settles a life, even when a hold survived a pre-deploy opening or a
        // reservation that ignored `life_at_stake=false`: the flag decides, not the hold.
        // Ultimo corte antes de Accounting y Roadmap: el tutorial del IDE nunca lleva monedas, XP ni vidas,
        // aunque el intento traiga otros valores guardados.
        boolean rewardFree = challenge != null && challenge.isIdeTutorial();
        boolean costsLife = !rewardFree && rewardRules.costsLife(category, verdict, itemEffects)
                && attempt.getLifeHoldId() != null && !attempt.isExam();
        ChallengeClosureResources resources = new ChallengeClosureResources(
                rewardFree ? ClosureEventMappings.coinsOrZero(null) : ClosureEventMappings.coinsOrZero(attempt.getCoins()),
                rewardFree || attempt.getExperience() == null ? 0 : attempt.getExperience(),
                !rewardFree && rewardRules.grantsLife(category, verdict),
                costsLife,
                ClosureEventMappings.parseItems(attempt.getUsedItems()),
                rewardFree ? List.of() : grantedBonuses(bonuses));
        ChallengeClosureResult closureResult = buildResult(
                attempt,
                version,
                verdict == AcademicResultStatus.PASSED ? STATUS_APPROVED : STATUS_DISAPPROVE,
                result.getScore() == null ? null : result.getScore().setScale(0, RoundingMode.HALF_UP).intValue(),
                occurredAt,
                ClosureMetadata.empty());
        ChallengeClosurePayload payload = buildPayload(
                attempt, version, challenge, resources, ClosurePerformer.student(attempt.getStudentId()), closureResult);

        return new Event<>(UUID.randomUUID(), ChallengeEventTypes.CHALLENGE_COMPLETED, occurredAt,
                attempt.getOrganizationId(), payload);
    }

    /** Builds an aborted event with no academic verdict or resource delta.
     * @param attempt exceptionally closed attempt
     * @param version pinned version, when present
     * @param challenge challenge, when present
     * @param reason exceptional closure reason
     * @param performer actor responsible for the closure
     * @param detail annulment detail, when present
     * @param cause specific exceptional closure cause, when applicable
     * @return aborted closure event
     */
    public Event<ChallengeClosurePayload> aborted(
            AttemptEntity attempt,
            ChallengeVersionEntity version,
            ChallengeEntity challenge,
            String reason,
            ClosurePerformer performer,
            String detail,
            ClosureCause cause) {
        String validReason = requireValidClosureReason(reason);
        Instant occurredAt = resolveOccurredAt(attempt);
        ChallengeClosureResources resources = new ChallengeClosureResources(
                ClosureEventMappings.coinsOrZero(null),
                0,
                false,
                false,
                ClosureEventMappings.parseItems(attempt.getUsedItems()));
        ChallengeClosureResult closureResult = buildResult(
                attempt,
                version,
                null,
                null,
                occurredAt,
                new ClosureMetadata(validReason, ClosureEventMappings.blankToNull(detail), cause));
        ChallengeClosurePayload payload = buildPayload(
                attempt, version, challenge, resources, performer, closureResult);

        return new Event<>(UUID.randomUUID(), ChallengeEventTypes.CHALLENGE_ABORTED, occurredAt,
                attempt.getOrganizationId(), payload);
    }

    /** Builds an expired attempt event when a time limit expires.
     * @param attempt expired attempt
     * @param challengeType content type
     * @param onTimeLimit effective action of the pinned version, sent so the
     *     content service can tell submit, close or keep the attempt open
     * @return expired event
     */
    public Event<AttemptExpiredPayload> expired(
            AttemptEntity attempt, ChallengeType challengeType, TimeLimitAction onTimeLimit) {
        Instant expiredAt = ClosureEventMappings.toInstant(attempt.getExpiresAt(), clock);
        AttemptExpiredPayload payload = new AttemptExpiredPayload(
                attempt.getId(),
                attempt.getChallengeId(),
                attempt.getStudentId(),
                attempt.getCourseCohortId(),
                challengeType == null ? null : challengeType.name(),
                expiredAt,
                onTimeLimit == null ? null : onTimeLimit.name());
        return new Event<>(UUID.randomUUID(), ChallengeEventTypes.ATTEMPT_EXPIRED,
                expiredAt != null ? expiredAt : Instant.now(), attempt.getOrganizationId(), payload);
    }

    /** Builds a status-changed event when an attempt changes state without a business event.
     * @param attempt attempt in its new state
     * @param challengeType content type, or null when unknown
     * @return status-changed event
     */
    public Event<AttemptStatusChangedPayload> statusChanged(AttemptEntity attempt, ChallengeType challengeType) {
        Instant occurredAt = Instant.now(clock);
        AttemptStatusChangedPayload payload = new AttemptStatusChangedPayload(
                attempt.getId(),
                attempt.getStudentId(),
                attempt.getCourseCohortId(),
                attempt.getChallengeId(),
                challengeType == null ? null : challengeType.name(),
                attempt.getStatus() == null ? null : attempt.getStatus().name(),
                occurredAt);
        return new Event<>(UUID.randomUUID(), ChallengeEventTypes.ATTEMPT_STATUS_CHANGED,
                occurredAt, attempt.getOrganizationId(), payload);
    }

    private static List<ChallengeClosureBonus> grantedBonuses(List<ChallengeClosureBonus> bonuses) {
        if (bonuses == null) {
            return List.of();
        }
        // A bonus that grants nothing (an LLM coins-only claim) is not a history row.
        return bonuses.stream().filter(bonus -> bonus != null && !bonus.grantsNothing()).toList();
    }

    private ChallengeClosurePayload buildPayload(
            AttemptEntity attempt,
            ChallengeVersionEntity version,
            ChallengeEntity challenge,
            ChallengeClosureResources resources,
            ClosurePerformer performer,
            ChallengeClosureResult result) {
        ClosurePerformer effectivePerformer = performer == null ? ClosurePerformer.system() : performer;
        return new ChallengeClosurePayload(
                resources,
                attempt.getStudentId(),
                attempt.getCourseCohortId(),
                attempt.getNodeId(),
                attempt.getId(),
                attempt.getChallengeId(),
                version == null ? null : version.getVersionNumber(),
                ClosureEventMappings.attemptType(ClosureEventMappings.categoryOf(attempt)),
                challenge == null || challenge.getType() == null ? null : challenge.getType().name(),
                ClosureEventMappings.difficulty(attempt, version),
                ClosureEventMappings.isMandatory(attempt, version),
                effectivePerformer.userId(),
                effectivePerformer.role(),
                result,
                challenge != null && challenge.isIdeTutorial() ? Boolean.TRUE : null);
    }

    private ChallengeClosureResult buildResult(
            AttemptEntity attempt,
            ChallengeVersionEntity version,
            String status,
            Integer score,
            Instant completedAt,
            ClosureMetadata closureMetadata) {
        Long resolutionSeconds = attempt.getResolutionDurationSeconds();
        return new ChallengeClosureResult(
                status,
                score,
                version == null ? null : AcademicVersions.definition(version).settings().maxScore(),
                completedAt,
                Boolean.TRUE.equals(attempt.getIsLate()),
                attempt.getAttemptNumber(),
                resolutionSeconds == null ? null : resolutionSeconds.doubleValue(),
                ClosureEventMappings.toInstant(attempt.getStartedAt(), clock),
                ClosureEventMappings.toInstant(attempt.getSubmittedAt(), clock),
                version == null ? null : ClosureEventMappings.approvalThreshold(version),
                version == null ? null : ClosureEventMappings.maxAttempts(attempt),
                isLastAttempt(attempt, version),
                closureMetadata.reason(),
                closureMetadata.detail(),
                closureMetadata.cause(),
                status == null ? null : attempt.getRequiredMinimumsMet());
    }

    /** Groups exceptional closure fields that are all null for completed events.
     * @param reason exceptional closure reason
     * @param detail optional detail written by the cancelling actor
     * @param cause specific exceptional closure cause
     */
    private record ClosureMetadata(String reason, String detail, ClosureCause cause) {
        private static ClosureMetadata empty() {
            return new ClosureMetadata(null, null, null);
        }
    }

    private boolean isLastAttempt(AttemptEntity attempt, ChallengeVersionEntity version) {
        if (attempt.getAttemptNumber() == null || version == null) {
            return false;
        }
        return attempt.getAttemptNumber() >= ClosureEventMappings.maxAttempts(attempt);
    }

    private static AcademicResultStatus requireFinalVerdict(AcademicResultStatus status) {
        if (status != AcademicResultStatus.PASSED && status != AcademicResultStatus.FAILED) {
            throw new IllegalStateException(
                    "Completed events require PASSED or FAILED verdict, got: " + status);
        }
        return status;
    }

    private static String requireValidClosureReason(String reason) {
        if (reason == null) {
            throw new IllegalArgumentException("Closure reason cannot be null");
        }
        try {
            return ClosureReason.valueOf(reason.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid closure reason for contract: " + reason, exception);
        }
    }

    private Instant resolveOccurredAt(AttemptEntity attempt) {
        Instant completedAt = ClosureEventMappings.toInstant(attempt.getCompletedAt(), clock);
        return completedAt == null ? Instant.now() : completedAt;
    }
}
