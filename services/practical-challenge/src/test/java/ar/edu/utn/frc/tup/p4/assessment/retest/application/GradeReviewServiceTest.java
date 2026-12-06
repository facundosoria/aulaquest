package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.GradeReviewService.GradeReview;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.AppliedReviews;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * What a student may know about the revisions of a grade: that they happened, when and how many, never who made
 * them or why. The read is authorized exactly as the correction is.
 */
class GradeReviewServiceTest {

    private static final Instant WHEN = Instant.parse("2026-10-30T12:00:00Z");

    private final CorrectionQueryService corrections = mock(CorrectionQueryService.class);
    private final RetestRepository retests = mock(RetestRepository.class);
    private final GradeReviewService service = new GradeReviewService(corrections, retests);

    @Test
    void aGradeRevisedByARetestSaysWhenAndHowManyTimesWithoutTheReason() {
        when(retests.findAppliedReviews("attempt-1")).thenReturn(Optional.of(new AppliedReviews(WHEN, 2, false)));

        GradeReview review = service.read("attempt-1", "student-1", true);

        assertThat(review).isEqualTo(new GradeReview(true, WHEN, GradeReviewService.TESTS_CHANGED, 2));
        verify(corrections).authorizedAttempt("attempt-1", "student-1", true, false);
    }

    @Test
    void aGradeRevisedWithTheCurrentRubricSaysSo() {
        when(retests.findAppliedReviews("attempt-1")).thenReturn(Optional.of(new AppliedReviews(WHEN, 1, true)));

        assertThat(service.read("attempt-1", "student-1", true))
                .isEqualTo(new GradeReview(true, WHEN, GradeReviewService.RUBRIC_CHANGED, 1));
    }

    @Test
    void aGradeNeverRevisedSaysSo() {
        when(retests.findAppliedReviews("attempt-1")).thenReturn(Optional.empty());

        assertThat(service.read("attempt-1", "professor-1", false)).isEqualTo(new GradeReview(false, null, null, 0));
        verify(corrections).authorizedAttempt("attempt-1", "professor-1", false, false);
    }

    @Test
    void anAttemptThatIsNotTheStudentsAnswersAsMissingAndReadsNothing() {
        doThrow(new AttemptNotFoundException("attempt-9")).when(corrections)
                .authorizedAttempt("attempt-9", "student-1", true, false);

        assertThatThrownBy(() -> service.read("attempt-9", "student-1", true))
                .isInstanceOf(AttemptNotFoundException.class);
        verifyNoInteractions(retests);
    }
}
