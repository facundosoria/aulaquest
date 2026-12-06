package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * AI permissions a running attempt follows, from the frozen node overrides.
 *
 * <p>The cohort has the last word: without AI permission no AI role travels, tutor or
 * corrector.</p>
 *
 * @see AttemptEntity
 */
@SuppressWarnings("PMD.CommentSize")
public final class NodeAiRules {

    private NodeAiRules() {
    }

    /** Whether the AI tutor may help during the attempt. The cohort has the last word.
     * @param settings settings of the pinned version
     * @param attempt attempt carrying the frozen node overrides, or null
     * @param cohortAiEnabled whether the course cohort allows AI
     * @return true when the tutor may answer during the attempt
     */
    public static boolean aiTutorAllowed(
            ChallengeSettings settings, AttemptEntity attempt, boolean cohortAiEnabled) {
        if (!cohortAiEnabled) {
            return false;
        }
        if (attempt != null && attempt.getNodeUsesAi() != null) {
            return Boolean.TRUE.equals(attempt.getNodeUsesAi());
        }
        return Boolean.TRUE.equals(settings.llmAllowed());
    }

    /** AI roles the node granted, parsed from the frozen column. A null return marks an
     * absent role list, distinct from an empty one that grants no role.
     * @param attempt attempt carrying the frozen node overrides, or null
     * @return the granted roles, or null when the node set no roles
     */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    public static List<String> aiCorrectorRoles(AttemptEntity attempt) {
        if (attempt == null || attempt.getNodeAiRoles() == null) {
            return null;
        }
        return Arrays.stream(attempt.getNodeAiRoles().split(","))
                .map(String::trim)
                .filter(role -> !role.isBlank())
                .map(role -> role.toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    /** AI roles the node granted, subject to the effective AI permission of the attempt.
     * The cohort and the node's own off switch have the last word, so a denied attempt
     * travels without any AI role: an empty list, never a null that would hand the
     * decision back to the pinned version.
     * @param attempt attempt carrying the frozen node overrides, or null
     * @param aiAllowed effective AI permission of the attempt
     * @return the granted roles; none travels when the permission is denied
     */
    public static List<String> aiCorrectorRoles(AttemptEntity attempt, boolean aiAllowed) {
        List<String> roles = aiCorrectorRoles(attempt);
        if (roles == null || aiAllowed) {
            return roles;
        }
        return List.of();
    }
}
