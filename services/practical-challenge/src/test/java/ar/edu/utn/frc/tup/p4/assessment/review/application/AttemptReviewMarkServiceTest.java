package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewMarkNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewMarkValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptReviewMarkRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The rules that make a mark defensible: a written argument, corroboration above an
 * observation, and only the documented transitions. A mark never grades an attempt.
 */
@ExtendWith(MockitoExtension.class)
class AttemptReviewMarkServiceTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String PROFESSOR_ID = "prof-1";
    private static final UUID FACT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID FACT_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String RATIONALE =
            "The pasted block has no previous copy in the attempt environment.";

    @Mock
    private AttemptReviewMarkRepository marks;

    @Captor
    private ArgumentCaptor<AttemptReviewMark> stored;

    private AttemptReviewMarkService service() {
        return new AttemptReviewMarkService(marks);
    }

    @Test
    void writesAnOpenObservationWithItsRationale() {
        service().create(ATTEMPT_ID,
                new AttemptReviewMarkService.CreateCommand("OTHER", "OBSERVATION", RATIONALE, List.of(), false),
                PROFESSOR_ID);

        verify(marks).insert(stored.capture());
        assertThat(stored.getValue().state()).isEqualTo(AttemptReviewMark.State.OPEN);
        assertThat(stored.getValue().confirmedAt()).isNull();
        assertThat(stored.getValue().createdBy()).isEqualTo(PROFESSOR_ID);
        assertThat(stored.getValue().rationale()).isEqualTo(RATIONALE);
        verify(marks).appendEvent(any(), eq(null), eq(AttemptReviewMark.State.OPEN), eq(PROFESSOR_ID),
                eq(null), any());
    }

    @Test
    void affirmsAtCreationWhenTheProfessorConfirms() {
        when(marks.evidenceBelongsToAttempt(ATTEMPT_ID, List.of(FACT_A, FACT_B))).thenReturn(true);
        service().create(ATTEMPT_ID,
                new AttemptReviewMarkService.CreateCommand("EXTERNAL_COPY", "SERIOUS", RATIONALE,
                        List.of(FACT_A, FACT_B), true),
                PROFESSOR_ID);

        verify(marks).insert(stored.capture());
        assertThat(stored.getValue().state()).isEqualTo(AttemptReviewMark.State.CONFIRMED);
        assertThat(stored.getValue().confirmedAt()).isNotNull();
    }

    @Test
    void rejectsASeverityAboveAnObservationWithoutCorroboration() {
        AttemptReviewMarkService service = service();

        assertThatThrownBy(() -> service.create(ATTEMPT_ID,
                new AttemptReviewMarkService.CreateCommand("EXTERNAL_COPY", "SUSPICION", RATIONALE,
                        List.of(FACT_A, FACT_A), false),
                PROFESSOR_ID))
                .isInstanceOf(ReviewMarkValidationException.class)
                .hasMessageContaining("cited facts");
        verify(marks, never()).insert(any());
    }

    @Test
    void rejectsAShortRationale() {
        AttemptReviewMarkService service = service();

        assertThatThrownBy(() -> service.create(ATTEMPT_ID,
                new AttemptReviewMarkService.CreateCommand("OTHER", "OBSERVATION", "copied", List.of(), false),
                PROFESSOR_ID))
                .isInstanceOf(ReviewMarkValidationException.class)
                .hasMessageContaining("rationale");
    }

    @Test
    void rejectsAnUnknownMotiveOrSeverity() {
        AttemptReviewMarkService service = service();

        assertThatThrownBy(() -> service.create(ATTEMPT_ID,
                new AttemptReviewMarkService.CreateCommand("TOTAL_PLAGIARISM", "SERIOUS", RATIONALE, List.of(), false),
                PROFESSOR_ID))
                .isInstanceOf(ReviewMarkValidationException.class);
        assertThatThrownBy(() -> service.create(ATTEMPT_ID,
                new AttemptReviewMarkService.CreateCommand("OTHER", "CRITICAL", RATIONALE, List.of(), false),
                PROFESSOR_ID))
                .isInstanceOf(ReviewMarkValidationException.class);
    }

    @Test
    void movesAnOpenMarkToConfirmedAndRecordsTheTrail() {
        AttemptReviewMark open = mark(AttemptReviewMark.State.OPEN, null);
        when(marks.find(ATTEMPT_ID, open.markId())).thenReturn(Optional.of(open));
        when(marks.updateState(eq(open.markId()), eq(AttemptReviewMark.State.OPEN),
                eq(AttemptReviewMark.State.CONFIRMED), any(), any())).thenReturn(true);

        AttemptReviewMark updated = service().changeState(ATTEMPT_ID, open.markId(), "CONFIRMED", PROFESSOR_ID,
                "Reviewed with the teaching team");

        assertThat(updated.state()).isEqualTo(AttemptReviewMark.State.CONFIRMED);
        assertThat(updated.confirmedAt()).isNotNull();
        verify(marks).updateState(eq(open.markId()), eq(AttemptReviewMark.State.OPEN),
                eq(AttemptReviewMark.State.CONFIRMED), any(), any());
        verify(marks).appendEvent(eq(open.markId()), eq(AttemptReviewMark.State.OPEN),
                eq(AttemptReviewMark.State.CONFIRMED), eq(PROFESSOR_ID), eq("Reviewed with the teaching team"), any());
    }

    @Test
    void rejectsATransitionOutOfAWithdrawnMark() {
        AttemptReviewMark withdrawn = mark(AttemptReviewMark.State.DISMISSED, null);
        when(marks.find(ATTEMPT_ID, withdrawn.markId())).thenReturn(Optional.of(withdrawn));
        AttemptReviewMarkService service = service();

        assertThatThrownBy(() -> service.changeState(ATTEMPT_ID, withdrawn.markId(), "CONFIRMED", PROFESSOR_ID,
                null))
                .isInstanceOf(ReviewMarkValidationException.class)
                .hasMessageContaining("cannot move");
        verify(marks, never()).updateState(any(), any(), any(), any(), any());
    }

    @Test
    void rejectsAnUnknownState() {
        AttemptReviewMark open = mark(AttemptReviewMark.State.OPEN, null);
        when(marks.find(ATTEMPT_ID, open.markId())).thenReturn(Optional.of(open));
        AttemptReviewMarkService service = service();

        assertThatThrownBy(() -> service.changeState(ATTEMPT_ID, open.markId(), "PENDING", PROFESSOR_ID, null))
                .isInstanceOf(ReviewMarkValidationException.class)
                .hasMessageContaining("Unknown review state");
    }

    @Test
    void failsWhenTheMarkBelongsToAnotherAttempt() {
        UUID missing = UUID.randomUUID();
        when(marks.find(ATTEMPT_ID, missing)).thenReturn(Optional.empty());
        AttemptReviewMarkService service = service();

        assertThatThrownBy(() -> service.changeState(ATTEMPT_ID, missing, "CONFIRMED", PROFESSOR_ID, null))
                .isInstanceOf(ReviewMarkNotFoundException.class);
    }

    @Test
    void listsTheMarksAndReadsTheVisibleOne() {
        AttemptReviewMark confirmed = mark(AttemptReviewMark.State.CONFIRMED, Instant.parse("2026-10-20T00:00:00Z"));
        when(marks.findByAttempt(ATTEMPT_ID)).thenReturn(List.of(confirmed));
        when(marks.findVisibleToStudent(ATTEMPT_ID)).thenReturn(Optional.of(confirmed));
        AttemptReviewMarkService service = service();

        assertThat(service.list(ATTEMPT_ID)).containsExactly(confirmed);
        assertThat(service.visibleToStudent(ATTEMPT_ID)).contains(confirmed);
    }

    @Test
    void rejectsForeignOrMissingFactsBeforeWritingAnything() {
        AttemptReviewMarkService service = service();
        assertThatThrownBy(() -> service.create(ATTEMPT_ID,
                new AttemptReviewMarkService.CreateCommand("OTHER", "OBSERVATION", RATIONALE,
                        List.of(FACT_A), true), PROFESSOR_ID))
                .isInstanceOf(ReviewMarkValidationException.class).hasMessageContaining("belonging");
        verify(marks, never()).insert(any());
        verify(marks, never()).appendEvent(any(), any(), any(), any(), any(), any());
    }

    @Test
    void refusesAConcurrentStateChangeWithoutAppendingAnAuditEvent() {
        AttemptReviewMark open = mark(AttemptReviewMark.State.OPEN, null);
        when(marks.find(ATTEMPT_ID, open.markId())).thenReturn(Optional.of(open));
        AttemptReviewMarkService service = service();
        assertThatThrownBy(() -> service.changeState(ATTEMPT_ID, open.markId(), "CONFIRMED",
                PROFESSOR_ID, null)).isInstanceOf(ReviewMarkValidationException.class)
                .hasMessageContaining("Reload");
        verify(marks, never()).appendEvent(any(), any(), any(), any(), any(), any());
    }

    @Test
    void preservesTheFirstConfirmationTimeOnReaffirmation() {
        Instant first = Instant.parse("2026-10-01T00:00:00Z");
        AttemptReviewMark appealed = mark(AttemptReviewMark.State.APPEALED, first);
        when(marks.find(ATTEMPT_ID, appealed.markId())).thenReturn(Optional.of(appealed));
        when(marks.updateState(eq(appealed.markId()), eq(AttemptReviewMark.State.APPEALED),
                eq(AttemptReviewMark.State.CONFIRMED), any(), any())).thenReturn(true);
        assertThat(service().changeState(ATTEMPT_ID, appealed.markId(), "CONFIRMED", PROFESSOR_ID, null)
                .confirmedAt()).isEqualTo(first);
    }

    private AttemptReviewMark mark(AttemptReviewMark.State state, Instant confirmedAt) {
        return new AttemptReviewMark(UUID.randomUUID(), ATTEMPT_ID, AttemptReviewMark.Motive.EXTERNAL_COPY,
                AttemptReviewMark.Severity.SUSPICION, state, RATIONALE, List.of(FACT_A, FACT_B), PROFESSOR_ID,
                Instant.parse("2026-10-20T00:00:00Z"), confirmedAt, Instant.parse("2026-10-20T00:00:00Z"));
    }
}
