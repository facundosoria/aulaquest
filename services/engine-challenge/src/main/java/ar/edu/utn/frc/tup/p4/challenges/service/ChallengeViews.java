package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeVersionResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.List;

/** Maps stored challenge snapshots to the existing wire contracts. */
public final class ChallengeViews {
    private ChallengeViews() {
    }

    /** Combines identity, lifecycle and academic values.
     * @param challenge stable identity
     * @param version selected snapshot
     * @return challenge response, with unknown permissions as null
     */
    @SuppressWarnings("PMD.CommentSize")
    public static ChallengeResponse challenge(ChallengeEntity challenge, ChallengeVersionEntity version) {
        return challenge(challenge, version, null, null);
    }

    /** Combines identity, lifecycle, academic values and the caller's permissions.
     * @param challenge stable identity
     * @param version selected snapshot
     * @param canReadContent whether the caller may read the challenge, or null when unknown
     * @param canEditContent whether the caller may edit the challenge, or null when unknown
     * @return challenge response
     */
    @SuppressWarnings("PMD.CommentSize")
    public static ChallengeResponse challenge(ChallengeEntity challenge, ChallengeVersionEntity version,
            Boolean canReadContent, Boolean canEditContent) {
        // One definition per item: completeness and settings both derive from it.
        AcademicDefinition definition = AcademicVersions.definition(version);
        return new ChallengeResponse(challenge.getId(), challenge.getAuthorId(), challenge.getType().name(),
                challenge.getStatus().name(), definition.isIncomplete(),
                challenge.getCurrentVersion(), version.getTitle(), version.getDescription(), version.getDifficulty().name(),
                version.getMandatory(), version.getRetries(), version.getApprovalThreshold(), version.getDueDate(),
                version.getContentReference(), challenge.getCreatedAt(),
                settings(definition.settings(), definition.xpSemantics()),
                challenge.getOpensAt(),
                challenge.isAutoPublish(),
                challenge.getCourseCohortId(),
                canReadContent,
                canEditContent);
    }

    /** Maps historical values and the existing enum-order changed-field list.
     * @param row historical snapshot
     * @return version response
     */
    public static ChallengeVersionResponse version(ChallengeVersionEntity row) {
        List<String> changed = row.getChangedFields() == null ? List.of()
                : row.getChangedFields().stream().sorted().map(Enum::name).toList();
        return new ChallengeVersionResponse(row.getId(), row.getVersionNumber(), row.getTitle(), row.getDescription(),
                row.getDifficulty().name(), row.getMandatory(), row.getRetries(), row.getApprovalThreshold(),
                row.getDueDate(), row.getContentReference(), changed, row.getCreatedBy(), row.getCreatedAt(),
                settings(AcademicVersions.definition(row).settings(), AcademicVersions.definition(row).xpSemantics()));
    }

    /** Maps the settings in effect for a version, with every default filled in.
     * @param row stored version
     * @return settings body
     */
    public static ChallengeSettingsBody settings(ChallengeVersionEntity row) {
        AcademicDefinition definition = AcademicVersions.definition(row);
        return settings(definition.settings(), definition.xpSemantics());
    }

    private static ChallengeSettingsBody settings(ChallengeSettings settings,
            XpSemantics xpSemantics) {
        return new ChallengeSettingsBody(
                name(settings.latePolicy()), settings.latePenaltyPercent(), settings.timeLimitMinutes(),
                name(settings.onTimeLimit()), settings.cooldownMinutes(), name(settings.gradingMode()), settings.maxScore(),
                settings.thresholdInclusive(), name(settings.scoreRounding()), name(settings.countedAttempt()),
                settings.coins(), settings.xp(),
                settings.qualityVariationEnabled(), settings.aiAdjustmentEnabled(), settings.itemsAllowed(),
                settings.allowedItemEffects(), settings.maxItemsPerAttempt(),
                settings.llmAllowed(), settings.llmComplexity(), name(settings.tutorMode()),
                name(settings.tutorMode()),
                name(settings.resultsVisibility()), name(xpSemantics), name(settings.correctionRelease()));
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
