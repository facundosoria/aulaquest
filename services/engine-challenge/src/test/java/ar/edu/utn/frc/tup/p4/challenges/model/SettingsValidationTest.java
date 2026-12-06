package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Write-time validation of the proportional XP score scale. */
class SettingsValidationTest {

    @Test
    void keepsTheConfiguredMaxScoreWhenExperienceIsConfigured() {
        ChallengeSettings settings = validate(body(200, 101));

        assertThat(settings.xp()).isEqualTo(200);
        assertThat(settings.maxScore()).isEqualTo(101);
    }

    @Test
    void acceptsMaxScoreAtTheCallbackScaleWhenExperienceIsConfigured() {
        ChallengeSettings settings = validate(body(200, 100));

        assertThat(settings.xp()).isEqualTo(200);
        assertThat(settings.maxScore()).isEqualTo(100);
    }

    @Test
    void keepsTheFullScoreScaleWhenExperienceIsNotConfigured() {
        ChallengeSettings settings = validate(body(null, 101));

        assertThat(settings.xp()).isNull();
        assertThat(settings.maxScore()).isEqualTo(101);
    }

    @Test
    void storesTheConfiguredExamAiCeiling() {
        assertThat(validate(withCeiling(true, "ASSISTED")).tutorMode()).isEqualTo(AiPolicy.ASSISTED);
        assertThatThrownBy(() -> validate(withCeiling(true, "NONE")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.assessmentAiCeiling must be one of SOCRATIC_TUTOR, ASSISTED, AGENT");
    }

    @Test
    void storesTheConfiguredTutorModeAndMirrorsItInTheLegacyCeiling() {
        ChallengeSettings settings = validate(withTutorMode(true, "AGENT"));

        assertThat(settings.tutorMode()).isEqualTo(AiPolicy.AGENT);
        assertThat(settings.tutorMode()).isEqualTo(AiPolicy.AGENT);
    }

    @Test
    void readsTheLegacyCeilingAsTheTutorModeWhenNoTutorModeIsSent() {
        assertThat(validate(withCeiling(true, "ASSISTED")).tutorMode()).isEqualTo(AiPolicy.ASSISTED);
    }

    @Test
    void theTutorModeWinsOverTheLegacyCeiling() {
        ChallengeSettingsBody both = new ChallengeSettingsBody(
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, true, null, "AGENT", "SOCRATIC_TUTOR", null, null, null);

        assertThat(validate(both).tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
    }

    @Test
    void leavesNoTutorModeWhenTheChallengeDoesNotAllowLlm() {
        assertThat(validate(withTutorMode(false, null)).tutorMode()).isNull();
    }

    @Test
    void rejectsATutorModeWithoutLlmAllowed() {
        assertThatThrownBy(() -> validate(withTutorMode(false, "ASSISTED")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.tutorMode requires settings.llm_allowed");
    }

    @Test
    void rejectsAnUnknownTutorModeAndNoneBecauseAiOffIsLlmAllowedFalse() {
        assertThatThrownBy(() -> validate(withTutorMode(true, "FULL")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.tutorMode must be one of");
        assertThatThrownBy(() -> validate(withTutorMode(true, "NONE")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.tutorMode must be one of SOCRATIC_TUTOR, ASSISTED, AGENT");
    }

    @Test
    void storesTheSocraticTutorWhenAnLlmAllowedChallengeOmitsTheCeiling() {
        assertThat(validate(withCeiling(true, null)).tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(validate(withCeiling(null, null)).tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
    }

    @Test
    void leavesNoCeilingWhenTheChallengeDoesNotAllowLlm() {
        assertThat(validate(withCeiling(false, null)).tutorMode()).isNull();
    }

    @Test
    void rejectsACeilingWithoutLlmAllowed() {
        assertThatThrownBy(() -> validate(withCeiling(false, "ASSISTED")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.assessmentAiCeiling requires settings.llm_allowed");
    }

    @Test
    void rejectsAnUnknownCeiling() {
        assertThatThrownBy(() -> validate(withCeiling(true, "FULL")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.assessmentAiCeiling must be one of");
    }

    @Test
    void tracksATutorModeChangeAsAVersionedField() {
        ChallengeSettings before = validate(withTutorMode(true, "SOCRATIC_TUTOR"));
        ChallengeSettings after = validate(withTutorMode(true, "AGENT"));
        Set<VersionedField> changed = EnumSet.noneOf(VersionedField.class);

        after.collectChanges(before, changed);

        assertThat(changed).containsExactly(VersionedField.TUTOR_MODE);
    }

    @ParameterizedTest
    @EnumSource(CorrectionRelease.class)
    void parsesEachCorrectionRelease(CorrectionRelease release) {
        assertThat(validate(withCorrectionRelease(release.name())).correctionRelease()).isEqualTo(release);
    }

    @Test
    void defaultsAndValidatesCorrectionRelease() {
        assertThat(validate(withCorrectionRelease(null)).correctionRelease()).isEqualTo(CorrectionRelease.ON_PASS);
        assertThatThrownBy(() -> validate(withCorrectionRelease("ALWAYS")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.correctionRelease must be one of ON_PASS, AFTER_NODE_CLOSE, NEVER");
    }

    private static ChallengeSettingsBody withCorrectionRelease(String release) {
        return new ChallengeSettingsBody(
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, release);
    }

    private static ChallengeSettingsBody withTutorMode(Boolean llmAllowed, String tutorMode) {
        return new ChallengeSettingsBody(
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, llmAllowed, null, null, tutorMode, null, null, null);
    }

    private static ChallengeSettingsBody withCeiling(Boolean llmAllowed, String ceiling) {
        return new ChallengeSettingsBody(
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, llmAllowed, null, ceiling, null, null, null, null);
    }

    private static ChallengeSettings validate(ChallengeSettingsBody body) {
        return SettingsValidation.validate(body, Set.of(), TimeLimitAction.MARK_LATE, null, null);
    }

    private static ChallengeSettingsBody body(Integer xp, Integer maxScore) {
        return new ChallengeSettingsBody(
                null, null, null, null, null, null, maxScore, null, null, null,
                null, xp, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
