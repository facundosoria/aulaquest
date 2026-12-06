package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.time.LocalDateTime;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies academic-field change detection, blank-text equality, and material readiness. */
class AcademicDefinitionTest {

    private static final AcademicDefinition BASE = new AcademicDefinition(
            "Sorting", "Implement sorting", ChallengeDifficulty.MEDIUM, 2, 60, "template-1",
            null, ChallengeSettings.defaults(), XpSemantics.FLAT);

    @Test
    @DisplayName("Plain title drops the markup typed into it and keeps the text")
    void plainTitleDropsMarkupAndKeepsTheText() {
        assertThat(AcademicDefinition.plainTitle("<b>Sorting</b>")).isEqualTo("Sorting");
        assertThat(AcademicDefinition.plainTitle("Sorting <i>basics</i>")).isEqualTo("Sorting basics");
        assertThat(AcademicDefinition.plainTitle("<img src=x onerror=alert(1)>Sorting"))
                .isEqualTo("Sorting");
    }

    @Test
    @DisplayName("Plain title drops script and style blocks with their content, never keeping the code")
    void plainTitleDropsScriptAndStyleBlocksWithTheirContent() {
        assertThat(AcademicDefinition.plainTitle("<script>alert(1)</script>Sorting"))
                .isEqualTo("Sorting");
        assertThat(AcademicDefinition.plainTitle("<style>body{display:none}</style>Sorting"))
                .isEqualTo("Sorting");
        assertThatThrownBy(() -> AcademicDefinition.plainTitle("<style>body{display:none}</style>"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("title must contain non-markup text");
    }

    @Test
    @DisplayName("Plain title keeps adjacent words apart and collapses the extra spaces")
    void plainTitleKeepsAdjacentWordsApartAndCollapsesSpaces() {
        assertThat(AcademicDefinition.plainTitle("<b>Sorting</b><b>basics</b>")).isEqualTo("Sorting basics");
        assertThat(AcademicDefinition.plainTitle("Sorting    basics")).isEqualTo("Sorting basics");
        assertThat(AcademicDefinition.plainTitle("  Sorting basics  ")).isEqualTo("Sorting basics");
    }

    @Test
    @DisplayName("Copy-time sanitizing drops the markup without rejecting what turns out blank")
    void plainTitleForCopySanitizesWithoutRejecting() {
        assertThat(AcademicDefinition.plainTitleForCopy("<b>Sorting</b>")).isEqualTo("Sorting");
        assertThat(AcademicDefinition.plainTitleForCopy("<script>alert(1)</script>")).isEmpty();
        assertThat(AcademicDefinition.plainTitleForCopy("   ")).isEmpty();
        assertThat(AcademicDefinition.plainTitleForCopy(null)).isNull();
    }

    @Test
    @DisplayName("A blank title keeps the definition incomplete, so a copy of a markup-only legacy title waits for its retitle")
    void blankTitleKeepsTheDefinitionIncomplete() {
        AcademicDefinition blank = new AcademicDefinition("  ", null, ChallengeDifficulty.MEDIUM, 2, 60,
                "template-1", null, ChallengeSettings.defaults(), XpSemantics.FLAT);
        assertThat(blank.isIncomplete()).isTrue();
    }

    @Test
    @DisplayName("Plain title rejects a title that was only markup, instead of storing it empty")
    void plainTitleRejectsATitleThatWasOnlyMarkup() {
        assertThatThrownBy(() -> AcademicDefinition.plainTitle("<img src=x onerror=alert(1)>"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("title must contain non-markup text");
        assertThatThrownBy(() -> AcademicDefinition.plainTitle("<script>alert(1)</script>"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("title");
    }

    @ParameterizedTest
    @MethodSource("singleFieldEdits")
    void detectsEveryAcademicFieldWithoutChangingOtherFields(VersionedField field, AcademicDefinition edited) {
        assertThat(edited.changesFrom(BASE)).containsExactly(field);
    }

    @Test
    void detectsNoChangeAndMultipleChangesIncludingNullableHistoricalValues() {
        assertThat(BASE.changesFrom(BASE)).isEmpty();
        AcademicDefinition edited = new AcademicDefinition(BASE.title(), BASE.description(), BASE.difficulty(),
                3, 70, BASE.contentReference(), BASE.dueDate(), BASE.settings(), XpSemantics.FLAT);
        assertThat(edited.changesFrom(BASE))
                .containsExactlyInAnyOrder(VersionedField.RETRIES, VersionedField.APPROVAL_THRESHOLD);
        AcademicDefinition historical = new AcademicDefinition(null, null, null, null, null, null, null,
                ChallengeSettings.defaults(), XpSemantics.FLAT);
        assertThat(historical.changesFrom(historical)).isEmpty();
    }

    @Test
    void versionsTheXpSemanticsChangeFromTheHistoricalFlatRule() {
        AcademicDefinition historical = new AcademicDefinition(BASE.title(), BASE.description(), BASE.difficulty(),
                BASE.retries(), BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(), BASE.settings(), XpSemantics.FLAT);

        assertThat(historical.xpSemantics()).isEqualTo(XpSemantics.FLAT);
        assertThat(historical.changesFrom(BASE)).isEmpty();

        AcademicDefinition proportional = new AcademicDefinition(BASE.title(), BASE.description(), BASE.difficulty(),
                BASE.retries(), BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(), BASE.settings(),
                XpSemantics.MAX_PROPORTIONAL);

        assertThat(proportional.changesFrom(historical)).containsExactly(VersionedField.XP_SEMANTICS);
    }

    @Test
    void replacingMaterialKeepsTheVersionedXpSemantics() {
        AcademicDefinition proportional = new AcademicDefinition(BASE.title(), BASE.description(), BASE.difficulty(),
                BASE.retries(), BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(), BASE.settings(),
                XpSemantics.MAX_PROPORTIONAL);

        assertThat(proportional.withContentReference("template-2").xpSemantics())
                .isEqualTo(XpSemantics.MAX_PROPORTIONAL);
    }

    @Test
    void versionsAChangedDueDate() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 18, 12, 0);
        AcademicDefinition edited = new AcademicDefinition(BASE.title(), BASE.description(), BASE.difficulty(),
                BASE.retries(), BASE.approvalThreshold(), BASE.contentReference(), dueDate, BASE.settings(), XpSemantics.FLAT);

        assertThat(edited.changesFrom(BASE)).containsExactly(VersionedField.DUE_DATE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t"})
    void absentAndBlankOptionalTextAreEqualWithoutRewritingStoredText(String text) {
        AcademicDefinition before = new AcademicDefinition(
                BASE.title(), null, BASE.difficulty(),
                BASE.retries(), BASE.approvalThreshold(), null, BASE.dueDate(), BASE.settings(), XpSemantics.FLAT);
        AcademicDefinition after = new AcademicDefinition(
                BASE.title(), text, BASE.difficulty(),
                BASE.retries(), BASE.approvalThreshold(), text, BASE.dueDate(), BASE.settings(), XpSemantics.FLAT);

        assertThat(after.changesFrom(before)).isEmpty();
        assertThat(after.description()).isEqualTo(text);
        assertThat(after.contentReference()).isEqualTo(text);
        assertThat(after.isIncomplete()).isTrue();
    }

    @Test
    void surroundingWhitespaceInNonblankTextStillProducesAnAcademicChange() {
        AcademicDefinition edited = new AcademicDefinition(BASE.title(), " " + BASE.description(), BASE.difficulty(),
                BASE.retries(), BASE.approvalThreshold(), BASE.contentReference() + " ",
                BASE.dueDate(), BASE.settings(), XpSemantics.FLAT);

        assertThat(edited.changesFrom(BASE))
                .containsExactlyInAnyOrder(VersionedField.DESCRIPTION, VersionedField.CONTENT_REFERENCE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "template-2"})
    void replacesOnlyMaterialAndPreservesReadiness(String reference) {
        AcademicDefinition changed = BASE.withContentReference(reference);

        assertThat(changed.title()).isEqualTo(BASE.title());
        assertThat(changed.description()).isEqualTo(BASE.description());
        assertThat(changed.difficulty()).isEqualTo(BASE.difficulty());
        assertThat(changed.retries()).isEqualTo(BASE.retries());
        assertThat(changed.approvalThreshold()).isEqualTo(BASE.approvalThreshold());
        assertThat(changed.contentReference()).isEqualTo(reference);
        assertThat(changed.settings()).isEqualTo(BASE.settings());
        assertThat(changed.isIncomplete()).isEqualTo(reference == null || reference.isBlank());
        assertThat(changed.changesFrom(BASE)).containsExactly(VersionedField.CONTENT_REFERENCE);
    }

    private static Stream<Arguments> singleFieldEdits() {
        return Stream.of(
                Arguments.of(VersionedField.TITLE, new AcademicDefinition(
                        "New title", BASE.description(), BASE.difficulty(), BASE.retries(),
                        BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(), BASE.settings(), XpSemantics.FLAT)),
                Arguments.of(VersionedField.DESCRIPTION, new AcademicDefinition(
                        BASE.title(), "New statement", BASE.difficulty(), BASE.retries(),
                        BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(), BASE.settings(), XpSemantics.FLAT)),
                Arguments.of(VersionedField.DIFFICULTY, new AcademicDefinition(
                        BASE.title(), BASE.description(), ChallengeDifficulty.ADVANCED,
                        BASE.retries(), BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(),
                        BASE.settings(), XpSemantics.FLAT)),
                Arguments.of(VersionedField.RETRIES, new AcademicDefinition(
                        BASE.title(), BASE.description(), BASE.difficulty(), 3,
                        BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(), BASE.settings(), XpSemantics.FLAT)),
                Arguments.of(VersionedField.APPROVAL_THRESHOLD, new AcademicDefinition(
                        BASE.title(), BASE.description(), BASE.difficulty(), BASE.retries(),
                        70, BASE.contentReference(), BASE.dueDate(), BASE.settings(), XpSemantics.FLAT)),
                Arguments.of(VersionedField.CONTENT_REFERENCE, BASE.withContentReference("template-2")),
                Arguments.of(VersionedField.TIME_LIMIT_MINUTES, new AcademicDefinition(
                        BASE.title(), BASE.description(), BASE.difficulty(), BASE.retries(),
                        BASE.approvalThreshold(), BASE.contentReference(), BASE.dueDate(), withTimeLimit(45), XpSemantics.FLAT)));
    }

    private static ChallengeSettings withTimeLimit(int minutes) {
        ChallengeSettings base = BASE.settings();
        return new ChallengeSettings(base.latePolicy(), base.latePenaltyPercent(),
                minutes, base.onTimeLimit(), base.cooldownMinutes(), base.gradingMode(), base.maxScore(),
                base.thresholdInclusive(), base.scoreRounding(), base.countedAttempt(),
                base.coins(), base.xp(), base.qualityVariationEnabled(), base.aiAdjustmentEnabled(),
                base.itemsAllowed(), base.allowedItemEffects(), base.maxItemsPerAttempt(),
                base.llmAllowed(), base.llmComplexity(),
                null,
                base.resultsVisibility(), base.correctionRelease());
    }
}
