package ar.edu.utn.frc.tup.p4.demo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * A ready-made solution of the demo challenge and what its correction should show.
 *
 * @param id identifier to use in the run URL
 * @param title short name
 * @param description what the code does, for the developer
 * @param expectedFeedback what the correction should show
 * @param files the student's files, to paste in the editor or to submit
 */
@SuppressWarnings("PMD.CommentSize")
public record DemoScenarioResponse(String id, String title, String description,
        @JsonProperty("expected_feedback") String expectedFeedback,
        List<DemoChallengeResponse.StarterFile> files) {
}
