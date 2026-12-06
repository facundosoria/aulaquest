package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Tunable thresholds, read limits and switches of the evidence read model.
 *
 * @param thresholds the signal thresholds
 * @param defaultLimit the page size used when the caller does not ask for one
 * @param maxLimit the largest page size the API accepts
 * @param auditEnabled whether every read writes the append-only access audit (TML-023)
 */
@ConfigurationProperties(prefix = "app.assessment.evidence")
@SuppressWarnings("PMD.CommentSize")
public record EvidenceProperties(
        @DefaultValue SignalThresholds thresholds,
        @DefaultValue("100") int defaultLimit,
        @DefaultValue("500") int maxLimit,
        @DefaultValue("true") boolean auditEnabled) {

    /** Smallest accepted page size. */
    private static final int MIN_LIMIT = 1;

    /** Validates the read limits at startup. */
    public EvidenceProperties {
        if (defaultLimit < MIN_LIMIT || maxLimit < MIN_LIMIT || defaultLimit > maxLimit) {
            throw new IllegalArgumentException(
                    "app.assessment.evidence limits must satisfy 1 <= default-limit <= max-limit");
        }
    }

    /**
     * Signal thresholds.
     *
     * @param clockSkewMs absolute batch skew above which CLOCK_SKEW is raised
     * @param pasteSizeChars paste size above which PASTE_BURST_VS_AI may be raised
     * @param offlineHeartbeatIntervals missed heartbeat intervals that mark an outage (CON-204)
     * @param gitCorrelationWindow maximum lookback for matching edits to an accepted push
     * @param silentPushWindow lookback for client file or PTY activity before a push
     * @param pasteAiWindow lookback after an AI response for a correlated paste (P13)
     * @param pasteAiSimilarity minimum Jaccard similarity between a paste and a response (P13)
     * @param pasteMinTokens minimum tokens of a paste compared with a response (P13)
     */
    public record SignalThresholds(
            @DefaultValue("5000") long clockSkewMs,
            @DefaultValue("2000") int pasteSizeChars,
            @DefaultValue("3") int offlineHeartbeatIntervals,
            @DefaultValue("PT5M") Duration gitCorrelationWindow,
            @DefaultValue("PT5M") Duration silentPushWindow,
            @DefaultValue("PT5M") Duration pasteAiWindow,
            @DefaultValue("0.6") double pasteAiSimilarity,
            @DefaultValue("25") int pasteMinTokens) {

        /** Accepted similarity range. */
        private static final double MIN_SIMILARITY = 0;

        /** Largest accepted similarity. */
        private static final double MAX_SIMILARITY = 1;

        /** Smallest accepted token minimum. */
        private static final int MIN_TOKENS = 1;

        /** Validates the Git signal windows and the paste-vs-AI thresholds at startup. */
        public SignalThresholds {
            requirePositive(gitCorrelationWindow,
                    "app.assessment.evidence.thresholds.git-correlation-window");
            requirePositive(silentPushWindow,
                    "app.assessment.evidence.thresholds.silent-push-window");
            requirePositive(pasteAiWindow,
                    "app.assessment.evidence.thresholds.paste-ai-window");
            if (pasteAiSimilarity <= MIN_SIMILARITY || pasteAiSimilarity > MAX_SIMILARITY) {
                throw new IllegalArgumentException(
                        "app.assessment.evidence.thresholds.paste-ai-similarity must be within (0, 1]");
            }
            if (pasteMinTokens < MIN_TOKENS) {
                throw new IllegalArgumentException(
                        "app.assessment.evidence.thresholds.paste-min-tokens must be positive");
            }
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
