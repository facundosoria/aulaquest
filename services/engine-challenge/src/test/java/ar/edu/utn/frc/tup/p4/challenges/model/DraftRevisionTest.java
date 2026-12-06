package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pins the identity a publication freeze is bound to. */
@SuppressWarnings("PMD.CommentSize")
class DraftRevisionTest {

    private static AcademicDefinition definition(String title, ChallengeSettings settings) {
        return new AcademicDefinition(title, "statement", ChallengeDifficulty.BASIC, 2, 60, "content-1",
                LocalDateTime.parse("2026-12-01T10:00:00"), settings, XpSemantics.FLAT);
    }

    @Test
    @DisplayName("the same definition always yields the same lowercase SHA-256 hex digest")
    void sameDefinitionSameRevision() {
        String first = DraftRevision.of(definition("Sorting", ChallengeSettings.defaults()));
        String second = DraftRevision.of(definition("Sorting", ChallengeSettings.defaults()));

        assertThat(first).isEqualTo(second).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("any academic change produces a different revision")
    void academicChangeChangesRevision() {
        String base = DraftRevision.of(definition("Sorting", ChallengeSettings.defaults()));

        assertThat(DraftRevision.of(definition("Searching", ChallengeSettings.defaults()))).isNotEqualTo(base);
        assertThat(DraftRevision.of(definition("Sorting", lowerScale()))).isNotEqualTo(base);
    }

    private static ChallengeSettings lowerScale() {
        return new ChallengeSettings(LatePolicy.ACCEPT, null, null, null, 0, GradingMode.AUTOMATIC, 50, false,
                ScoreRounding.HALF_UP, CountedAttempt.BEST, null, null, true, true, false, List.of(), null, true,
                null, null, ResultsVisibility.ON_CORRECTION, null);
    }

    @Test
    @DisplayName("absent values do not collide with the text 'null'")
    void absentValuesAreDistinct() {
        AcademicDefinition absent = definition(null, ChallengeSettings.defaults());
        AcademicDefinition literal = definition("null", ChallengeSettings.defaults());

        assertThat(DraftRevision.of(absent)).isNotEqualTo(DraftRevision.of(literal));
    }

    private static AcademicDefinition text(String contentReference, String description) {
        return new AcademicDefinition("Sorting", description, ChallengeDifficulty.BASIC, 2, 60, contentReference,
                null, ChallengeSettings.defaults(), XpSemantics.FLAT);
    }

    @Test
    @DisplayName("quotes and separators inside adjacent fields cannot shift into each other")
    void adjacentFieldsWithSeparatorsDoNotCollide() {
        AcademicDefinition first = text("x',description='y", "z");
        AcademicDefinition second = text("x", "y',description='z");

        assertThat(DraftRevision.of(first)).isNotEqualTo(DraftRevision.of(second));
    }

    @Test
    @DisplayName("a value cannot be split or merged across the structural characters of the encoding")
    void structuralCharactersStayInsideTheirValue() {
        String base = DraftRevision.of(text("a", "b"));

        assertThat(DraftRevision.of(text("a},description=v1:b", ""))).isNotEqualTo(base);
        assertThat(DraftRevision.of(text("a", "b},dueDate=~"))).isNotEqualTo(base);
        assertThat(DraftRevision.of(text("a1:b", ""))).isNotEqualTo(DraftRevision.of(text("a", "1:b")));
        assertThat(DraftRevision.of(text("", "ab"))).isNotEqualTo(DraftRevision.of(text("a", "b")));
        assertThat(DraftRevision.of(text("a", null))).isNotEqualTo(DraftRevision.of(text("a", "~")));
    }

    @Test
    @DisplayName("practical revision pins the challenge id as content reference and includes item collections")
    void ofPracticalFixesContentReferenceAndEncodesCollections() {
        UUID challengeId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        ChallengeSettings withEffects = new ChallengeSettings(LatePolicy.ACCEPT, null, null, null, 0,
                GradingMode.AUTOMATIC, 100, false, ScoreRounding.HALF_UP, CountedAttempt.BEST, null, null, true,
                true, true, List.of("ABSORB_FAILURE", "XP_MULTIPLIER"), 2, false, null,
                null, ResultsVisibility.ON_CORRECTION, null);
        AcademicDefinition withoutRef = new AcademicDefinition("Practical", "statement", ChallengeDifficulty.BASIC,
                2, 60, null, null, withEffects, XpSemantics.FLAT);
        AcademicDefinition withRef = withoutRef.withContentReference(challengeId.toString());

        assertThat(DraftRevision.ofPractical(challengeId, withoutRef))
                .isEqualTo(DraftRevision.of(withRef))
                .isNotEqualTo(DraftRevision.of(withoutRef));
    }
}
