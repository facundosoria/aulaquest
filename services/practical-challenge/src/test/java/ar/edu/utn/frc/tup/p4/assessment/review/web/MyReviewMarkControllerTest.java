package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptReviewMarkService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyReviewMarkResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * The student side of a mark: only the owner reaches it, and only the student projection
 * leaves, so the network response cannot reveal what the review was built on.
 */
@ExtendWith(MockitoExtension.class)
class MyReviewMarkControllerTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String STUDENT_ID = "student-1";
    private static final String OTHER_STUDENT_ID = "student-2";
    private static final Instant CONFIRMED_AT = Instant.parse("2026-10-20T12:00:00Z");

    @Mock
    private AttemptReviewMarkService marks;

    @Mock
    private AttemptJpaRepository attempts;

    @Test
    void answersTheStudentProjectionOfTheAffirmedMark() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt(STUDENT_ID)));
        when(marks.visibleToStudent(ATTEMPT_ID)).thenReturn(Optional.of(mark()));

        ResponseEntity<MyReviewMarkResponse> response =
                new MyReviewMarkController(marks, attempts).mine(ATTEMPT_ID, STUDENT_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        MyReviewMarkResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.severity()).isEqualTo("SUSPICION");
        assertThat(body.motive()).isEqualTo("EXTERNAL_COPY");
        assertThat(body.state()).isEqualTo("CONFIRMED");
        assertThat(body.rationale()).contains("pasted block");
        assertThat(body.confirmedAt()).isEqualTo(CONFIRMED_AT);
    }

    @Test
    void answersNoContentWhenNothingIsAffirmedYet() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt(STUDENT_ID)));
        when(marks.visibleToStudent(ATTEMPT_ID)).thenReturn(Optional.empty());

        ResponseEntity<MyReviewMarkResponse> response =
                new MyReviewMarkController(marks, attempts).mine(ATTEMPT_ID, STUDENT_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void refusesAnotherStudent() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt(STUDENT_ID)));
        MyReviewMarkController controller = new MyReviewMarkController(marks, attempts);

        assertThatThrownBy(() -> controller.mine(ATTEMPT_ID, OTHER_STUDENT_ID))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void reportsAMissingAttempt() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.empty());
        MyReviewMarkController controller = new MyReviewMarkController(marks, attempts);

        assertThatThrownBy(() -> controller.mine(ATTEMPT_ID, STUDENT_ID))
                .isInstanceOf(EvidenceAttemptNotFoundException.class);
    }

    private AttemptEntity attempt(String studentId) {
        return AttemptEntity.builder().id(ATTEMPT_ID).studentId(studentId).build();
    }

    private AttemptReviewMark mark() {
        return new AttemptReviewMark(UUID.randomUUID(), ATTEMPT_ID, AttemptReviewMark.Motive.EXTERNAL_COPY,
                AttemptReviewMark.Severity.SUSPICION, AttemptReviewMark.State.CONFIRMED,
                "The pasted block has no previous copy in the environment.",
                List.of(UUID.randomUUID(), UUID.randomUUID()), "prof-1",
                Instant.parse("2026-10-20T11:00:00Z"), CONFIRMED_AT, CONFIRMED_AT);
    }
}
