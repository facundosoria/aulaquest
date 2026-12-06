package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The copy a re-correction is rebuilt from: the frozen files with the suggestions applied again, or the frozen
 * files as they are for a retest, which has no review to read.
 */
class RegradeCopiesTest {

    private static final String ATTEMPT = "attempt-1";
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final RegradeInputs inputs = mock(RegradeInputs.class);
    private final AttemptCodeReviewRepository reviews = mock(AttemptCodeReviewRepository.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final RegradeCopies copies = new RegradeCopies(inputs, reviews, attempts);

    @Test
    void theReferencesStoredWithARetestRunWinOverTheOnesPinnedToTheAttempt() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        copies.setReferenceOverrides(overrides);
        var stored = new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences("t".repeat(40),
                "n".repeat(40), UUID.randomUUID().toString());
        AttemptRegrade retest = retest();
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).build();
        when(overrides.bugFixOf(retest.regradeId())).thenReturn(java.util.Optional.of(stored));
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(java.util.Optional.of(attempt));
        when(inputs.typeRuleVersion(attempt)).thenReturn(1);

        // The stored commits and baseline win, and the grading rule is still the one pinned to the attempt.
        assertThat(copies.bugFixReferencesOf(retest)).isEqualTo(
                new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences(stored.templateSha(),
                        stored.testsSha(), stored.baselineId(), 1));
        org.mockito.Mockito.verify(inputs, org.mockito.Mockito.never()).references(attempt);
    }

    @Test
    void withoutStoredReferencesTheOnesPinnedToTheAttemptAreUsed() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        copies.setReferenceOverrides(overrides);
        AttemptRegrade retest = retest();
        var pinned = new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences("t".repeat(40),
                "o".repeat(40), UUID.randomUUID().toString());
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).build();
        when(overrides.bugFixOf(retest.regradeId())).thenReturn(java.util.Optional.empty());
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(java.util.Optional.of(attempt));
        when(inputs.references(attempt)).thenReturn(pinned);

        assertThat(copies.bugFixReferencesOf(retest)).isSameAs(pinned);
    }

    @Test
    void theRefactoringReferencesStoredWithARetestRunWinOverTheOnesPinnedToTheAttempt() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        copies.setReferenceOverrides(overrides);
        var stored = new ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences(
                "t".repeat(40), "n".repeat(40), UUID.randomUUID().toString());
        AttemptRegrade retest = retest();
        when(overrides.refactoringOf(retest.regradeId())).thenReturn(java.util.Optional.of(stored));

        assertThat(copies.refactoringReferencesOf(retest)).isSameAs(stored);
        verifyNoInteractions(inputs);
    }

    @Test
    void theRubricStoredWithARetestRunWinsOverTheOnePinnedToTheAttempt() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        copies.setReferenceOverrides(overrides);
        AttemptRegrade retest = retest();
        UUID profileId = UUID.randomUUID();
        var profile = ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile.builder().id("current").version(2).build();
        when(overrides.profileOf(retest.regradeId())).thenReturn(java.util.Optional.of(profileId));
        when(inputs.profileById(profileId)).thenReturn(profile);

        assertThat(copies.profileOf(retest)).isSameAs(profile);
        verifyNoInteractions(attempts);
    }

    private static AttemptRegrade retest() {
        return new AttemptRegrade(UUID.randomUUID(), ATTEMPT, null, null, "c".repeat(40), List.of(), null,
                RegradeStatus.PENDING, null, null, List.of(), null, "professor-1", NOW, null);
    }

    @Test
    void aRetestHasNoReviewSoItsCopyIsTheFrozenFilesUntouched() {
        List<SourceFile> frozen = List.of(SourceFile.builder().path("src/Main.java").content("a\n").build());
        when(inputs.files(ATTEMPT)).thenReturn(frozen);
        AttemptRegrade retest = new AttemptRegrade(UUID.randomUUID(), ATTEMPT, null, null, "c".repeat(40), List.of(),
                null, RegradeStatus.PENDING, null, null, List.of(), null, "professor-1", NOW, null);

        assertThat(copies.copyOf(retest)).isSameAs(frozen);
        verifyNoInteractions(reviews);
    }
}
