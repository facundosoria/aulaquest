package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Identifies the business category of an attempt opened from Roadmap.
 *
 * <p>This is intentionally different from {@link ChallengeType}, which
 * identifies whether challenge content is theoretical or practical.
 */
public enum AttemptType {
    /** Regular lifecycle attempt, consumes the normal attempt counter. */
    NORMAL,
    /** Life recovery attempt, does not consume the normal attempt counter. */
    LIVES,
    /**
     * Lives profile that does not put a life at stake when the attempt opens. Its
     * historical name is kept on purpose: it identifies the lives profile, not an
     * AI-generated challenge (the AI permission travels as {@code llm_allowed}).
     */
    LLM,
    /**
     * Exam attempt: counts as a normal attempt, never puts a life at stake.
     * It keeps the numbered series (and its retry budget) of the NORMAL type, so the
     * attempt number, the XP and the closure flow do not change; only the life
     * settlement is skipped.
     */
    EXAM;

    /**
     * Maps the public attempt type to the internal persistence category.
     *
     * @return matching internal category
     */
    public ChallengeCategory toChallengeCategory() {
        return switch (this) {
            case NORMAL, EXAM -> ChallengeCategory.NORMAL;
            case LIVES -> ChallengeCategory.RECOVERY;
            case LLM -> ChallengeCategory.LLM;
        };
    }
}
