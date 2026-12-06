package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ChangeReviewMarkStateRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CreateReviewMarkRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyReviewMarkResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewMarkResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Pins the complete HTTP object shapes, including the absence of professor-only student fields. */
class ReviewMarkWireContractTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void creationAndTransitionBodiesRoundTripUsingOnlySnakeCaseKeys() {
        CreateReviewMarkRequest create = new CreateReviewMarkRequest("EXTERNAL_COPY", "SUSPICION",
                "The professor reviewed the cited evidence.", List.of(UUID.randomUUID(), UUID.randomUUID()), true);
        String wire = JSON.writeValueAsString(create);
        assertThat(JSON.readTree(wire).propertyNames()).containsExactlyInAnyOrder(
                "motive", "severity", "rationale", "evidence_event_ids", "confirm");
        assertThat(JSON.readValue(wire, CreateReviewMarkRequest.class)).isEqualTo(create);

        ChangeReviewMarkStateRequest transition = new ChangeReviewMarkStateRequest("APPEALED", "Student account");
        String stateWire = JSON.writeValueAsString(transition);
        assertThat(JSON.readTree(stateWire).propertyNames()).containsExactlyInAnyOrder("state", "note");
        assertThat(JSON.readValue(stateWire, ChangeReviewMarkStateRequest.class)).isEqualTo(transition);
    }

    @Test
    void teacherAndStudentResponsesHaveSeparateExplicitShapesAndEnglishCodes() {
        Instant now = Instant.parse("2026-10-20T12:00:00Z");
        AttemptReviewMark mark = new AttemptReviewMark(UUID.randomUUID(), "attempt-1",
                AttemptReviewMark.Motive.UNDECLARED_AI_USE, AttemptReviewMark.Severity.SERIOUS,
                AttemptReviewMark.State.CONFIRMED, "The professor reviewed the cited evidence.",
                List.of(UUID.randomUUID(), UUID.randomUUID()), "professor-1", now, now, now);
        ReviewMarkResponse teacher = ReviewMarkResponse.from(mark);
        String teacherWire = JSON.writeValueAsString(teacher);
        assertThat(JSON.readTree(teacherWire).propertyNames()).containsExactlyInAnyOrder("mark_id", "motive",
                "severity", "state", "rationale", "evidence_event_ids", "created_by", "created_at", "confirmed_at");
        assertThat(JSON.readValue(teacherWire, ReviewMarkResponse.class)).isEqualTo(teacher);

        MyReviewMarkResponse student = MyReviewMarkResponse.from(mark);
        String studentWire = JSON.writeValueAsString(student);
        assertThat(JSON.readTree(studentWire).propertyNames()).containsExactlyInAnyOrder(
                "motive", "severity", "state", "rationale", "confirmed_at");
        assertThat(studentWire).contains("UNDECLARED_AI_USE", "SERIOUS", "CONFIRMED")
                .doesNotContain(mark.markId().toString(), "professor-1", "evidence_event_ids");
        assertThat(JSON.readValue(studentWire, MyReviewMarkResponse.class)).isEqualTo(student);
    }
}
