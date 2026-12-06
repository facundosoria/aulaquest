package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Up to four stretches of code a professor can ask the student to explain, each with the reason it was picked and
 * the events behind it. A reason to ask, never a charge.
 *
 * @param attemptId the attempt read
 * @param points the stretches, most notable first
 */
@SuppressWarnings("PMD.CommentSize")
public record DefensePointsResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("points") List<Point> points) {

    /**
     * One stretch to ask about.
     *
     * @param reasonCode the signal that picked it, a flag code
     * @param file the file it is in, or null
     * @param fragment the first lines of the text, or null when the text was never recorded
     * @param chars how many characters it adds
     * @param eventIds the events that explain the pick
     */
    public record Point(
            @JsonProperty("reason_code") String reasonCode,
            @JsonProperty("file") String file,
            @JsonProperty("fragment") String fragment,
            @JsonProperty("chars") long chars,
            @JsonProperty("event_ids") List<String> eventIds) {
    }
}
