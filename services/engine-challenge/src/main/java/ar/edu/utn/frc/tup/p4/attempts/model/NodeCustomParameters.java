package ar.edu.utn.frc.tup.p4.attempts.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Node-level overrides the Roadmap gate reports when an attempt opens (#302).
 *
 * <p>The values are already sanitized: unusable numbers are dropped (the pinned version
 * stays in charge) and item types and AI roles outside the platform vocabulary are removed,
 * so a misconfigured node cannot grant a role the engine does not know.
 *
 * @param timeLimitMinutes positive session limit in minutes, or null when the version applies
 * @param allowedRetries non-negative retry count, or null when the version applies
 * @param allowedItemTypes recognized item types in authoring vocabulary, empty for none, or null
 * @param examMode whether the node runs the challenge as an exam
 * @param difficulty effective difficulty key from PAR-01, or null when the version applies (#403)
 * @param usesAi whether the node uses AI, or null when the pinned version decides
 * @param aiRoles AI roles the node grants, empty for none, or null when the pinned version decides
 * @param itemsAllowed whether the node admits items at all, or null when the pinned version applies
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public record NodeCustomParameters(
        Integer timeLimitMinutes,
        Integer allowedRetries,
        List<String> allowedItemTypes,
        boolean examMode,
        String difficulty,
        Boolean usesAi,
        List<String> aiRoles,
        Boolean itemsAllowed) {

    /** AI roles the engine understands; any other reported role is dropped. */
    private static final Set<String> KNOWN_AI_ROLES = Set.of("TUTOR", "CORRECTOR");

    /** Canonical instance for a gate that reports no node parameters at all. */
    public static final NodeCustomParameters NONE =
            new NodeCustomParameters(null, null, null, false, null, null, null, null);

    /**
     * Backward-compatible constructor omitting the difficulty override.
     *
     * @param timeLimitMinutesValue session time limit in minutes
     * @param allowedRetriesValue retries allowed by the node
     * @param allowedItemTypesValue item types allowed by the node
     * @param examModeValue whether the node runs the challenge as an exam
     */
    public NodeCustomParameters(
            Integer timeLimitMinutesValue,
            Integer allowedRetriesValue,
            List<String> allowedItemTypesValue,
            boolean examModeValue) {
        this(timeLimitMinutesValue, allowedRetriesValue, allowedItemTypesValue, examModeValue, null);
    }

    /**
     * Backward-compatible constructor omitting the AI and item overrides.
     *
     * @param timeLimitMinutesValue session time limit in minutes
     * @param allowedRetriesValue retries allowed by the node
     * @param allowedItemTypesValue item types allowed by the node
     * @param examModeValue whether the node runs the challenge as an exam
     * @param difficultyValue effective difficulty key from PAR-01
     */
    public NodeCustomParameters(
            Integer timeLimitMinutesValue,
            Integer allowedRetriesValue,
            List<String> allowedItemTypesValue,
            boolean examModeValue,
            String difficultyValue) {
        this(timeLimitMinutesValue, allowedRetriesValue, allowedItemTypesValue, examModeValue,
                difficultyValue, null, null, null);
    }

    /** Keeps only usable item types and AI roles, and sanitizes the difficulty string. */
    public NodeCustomParameters {
        if (allowedItemTypes != null) {
            allowedItemTypes = allowedItemTypes.stream()
                    .filter(type -> type != null && !type.isBlank())
                    .map(String::trim)
                    .map(NodeCustomParameters::knownEffect)
                    .filter(Objects::nonNull)
                    .collect(Collectors.collectingAndThen(Collectors.toList(), List::copyOf));
        }
        if (aiRoles != null) {
            aiRoles = aiRoles.stream()
                    .filter(role -> role != null && !role.isBlank())
                    .map(role -> role.trim().toUpperCase(Locale.ROOT))
                    .filter(KNOWN_AI_ROLES::contains)
                    .distinct()
                    .collect(Collectors.collectingAndThen(Collectors.toList(), List::copyOf));
        }
        difficulty = difficulty == null || difficulty.isBlank()
                ? null : difficulty.trim().toLowerCase(Locale.ROOT);
    }

    /** Whether the node stated an exact item-type list, even an empty one.
     * @return true only when the gate reported the field
     */
    public boolean restrictsItemTypes() {
        return allowedItemTypes != null;
    }

    /** Whether the node stated an exact AI role list, even an empty one.
     * @return true only when the gate reported the field
     */
    public boolean restrictsAiRoles() {
        return aiRoles != null;
    }

    /** Sanitizes one reported type, keeping only the platform vocabulary.
     * @param type reported type name
     * @return the same name when the enum recognizes it, null otherwise
     */
    private static String knownEffect(String type) {
        try {
            return AllowedItemEffect.valueOf(type).name();
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
