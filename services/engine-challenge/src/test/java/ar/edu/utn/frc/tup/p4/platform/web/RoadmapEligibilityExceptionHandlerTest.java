package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;

/** Verifies Roadmap rejection mapping without leaking unstable messages. */
class RoadmapEligibilityExceptionHandlerTest {

    private final RoadmapEligibilityExceptionHandler handler =
            new RoadmapEligibilityExceptionHandler(
                    new ProblemDetailsFactory(mock(ObjectMapper.class)));

    @Test
    void exposesTheRawFunctionalReasonWhenRoadmapSuppliesIt() {
        var response = handler.handleStudentNotEligible(
                new StudentNotEligibleException("course_prerequisite_missing"), request());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/student-not-eligible");
        assertThat(response.getBody().getProperties())
                .containsEntry("reason", "course_prerequisite_missing");
    }

    @Test
    void omitsTheReasonExtensionWhenRoadmapReturnsBlankInput() {
        var response = handler.handleStudentNotEligible(
                new StudentNotEligibleException("  "), request());

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties()).doesNotContainKey("reason");
        assertThat(response.getBody().getDetail())
                .isEqualTo("The student is not eligible to start this challenge.");
    }

    @Test
    void anIneligibleStudentAnswersTheEngineEligibilityCode() {
        var response = handler.handleStudentNotEligible(
                new StudentNotEligibleException("prerequisite_pending"), request());

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties())
                .containsEntry("code", "ENGINE_STUDENT_NOT_ELIGIBLE")
                .containsEntry("reason", "prerequisite_pending");
    }

    @Test
    void anIneligibleStudentNamesTheRoadmapReasonAsAParam() {
        var response = handler.handleStudentNotEligible(
                new StudentNotEligibleException("date_restricted"), request());

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties().get("params"))
                .isEqualTo(Map.of("reason", "date_restricted"));
    }

    @Test
    void anIneligibleStudentWithABlankReasonHasNoReasonParam() {
        var response = handler.handleStudentNotEligible(new StudentNotEligibleException(" "), request());

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties().get("params")).isEqualTo(Map.of());
    }

    @Test
    void anIneligibleStudentWithoutReasonStillAnswersTheEngineEligibilityCode() {
        var response = handler.handleStudentNotEligible(new StudentNotEligibleException(), request());

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties())
                .containsEntry("code", "ENGINE_STUDENT_NOT_ELIGIBLE")
                .containsKeys("params", "errors", "timestamp")
                .doesNotContainKey("reason");
    }

    private HttpServletRequest request() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/engine-challenge/challenges/42/attempts");
        return request;
    }
}
