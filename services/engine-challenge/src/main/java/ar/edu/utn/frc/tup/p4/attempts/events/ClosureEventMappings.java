package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.attempts.model.StoredItems;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/** Maps stored attempt values to the closure event vocabulary. */
@SuppressWarnings("PMD.CommentSize")
final class ClosureEventMappings {
    /** Decimal scale of published coin amounts. */
    private static final int COIN_SCALE = 2;

    private ClosureEventMappings() {
    }

    static ChallengeCategory categoryOf(AttemptEntity attempt) {
        return attempt.getCategory() == null ? ChallengeCategory.NORMAL : attempt.getCategory();
    }

    static String attemptType(ChallengeCategory category) {
        return switch (category) {
            case NORMAL -> AttemptType.NORMAL.name();
            case RECOVERY -> AttemptType.LIVES.name();
            case LLM -> AttemptType.LLM.name();
        };
    }

    /**
     * Resolves the closure event difficulty, preserving the wire enum (BASIC, MEDIUM, ADVANCED).
     * The node difficulty override is used when it maps to a canonical difficulty level;
     * custom or unrecognized keys fall back to the pinned version difficulty (#403).
     *
     * @param attempt closed attempt, when present
     * @param version pinned challenge version, when present
     * @return BASIC, MEDIUM, ADVANCED, or null
     */
    static String difficulty(AttemptEntity attempt, ChallengeVersionEntity version) {
        if (attempt != null && attempt.getCategory() != ChallengeCategory.LLM
                && attempt.getCategory() != ChallengeCategory.RECOVERY
                && attempt.getNodeDifficulty() != null) {
            String nodeDiff = attempt.getNodeDifficulty().trim().toLowerCase(Locale.ROOT);
            if (CourseParameters.DIFFICULTY_EASY.equals(nodeDiff) || "basic".equals(nodeDiff)) {
                return ChallengeDifficulty.BASIC.name();
            }
            if (CourseParameters.DIFFICULTY_MEDIUM.equals(nodeDiff)) {
                return ChallengeDifficulty.MEDIUM.name();
            }
            if (CourseParameters.DIFFICULTY_HARD.equals(nodeDiff) || "advanced".equals(nodeDiff)) {
                return ChallengeDifficulty.ADVANCED.name();
            }
        }
        if (version == null || version.getDifficulty() == null) {
            return null;
        }
        return version.getDifficulty().name();
    }

    static BigDecimal coinsOrZero(BigDecimal coins) {
        BigDecimal value = coins == null ? BigDecimal.ZERO : coins;
        return value.setScale(COIN_SCALE, RoundingMode.HALF_UP);
    }

    static List<String> parseItems(String usedItems) {
        return StoredItems.ids(usedItems);
    }

    /**
     * Series attempt limit persisted with the attempt whose closure is being published.
     * A RECOVERY or LLM attempt opened before the series started carries the prospective
     * allowance. The value already combines the node override (#302) and the cohort
     * PAR-13 ceiling resolved by that opening, so it agrees with the progress views.
     * @param attempt attempt whose closure is being published
     * @return one initial attempt plus the additional attempts of its series
     */
    static int maxAttempts(AttemptEntity attempt) {
        return 1 + attempt.requireEffectiveRetries();
    }

    static int approvalThreshold(ChallengeVersionEntity version) {
        return version.getApprovalThreshold() == null
                ? AttemptRewardRules.DEFAULT_APPROVAL_THRESHOLD
                : version.getApprovalThreshold();
    }

    static boolean isMandatory(AttemptEntity attempt, ChallengeVersionEntity version) {
        if (attempt != null && attempt.getIsMandatory() != null) {
            return attempt.getIsMandatory();
        }
        if (version != null && version.getMandatory() != null) {
            return version.getMandatory();
        }
        return false;
    }

    static Instant toInstant(LocalDateTime value, Clock clock) {
        return value == null ? null : value.atZone(clock.getZone()).toInstant();
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
