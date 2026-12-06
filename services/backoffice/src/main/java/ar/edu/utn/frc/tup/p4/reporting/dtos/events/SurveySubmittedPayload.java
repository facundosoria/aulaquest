package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Proposed payload of {@code SURVEY_SUBMITTED} from {@code courses.events}.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class SurveySubmittedPayload {

    /** Course the survey answer belongs to. Supports course_id and courseId. */
    @JsonProperty("course_id")
    @JsonAlias({"courseId"})
    private String courseId;

    /** What the survey asks about (COURSE or CONTENT). */
    private String dimension;

    /** Stars of the answer, 1 to 5, or null when abstaining. */
    private Integer stars;

    /** Whether the student chose not to answer. */
    private Boolean abstention;
}
