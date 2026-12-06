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
 * Payload of {@code SURVEY_SUMMARY_CLOSED} event from {@code courses.events}.
 * Carries aggregated counts only upon survey close (RF-ENC-04, RF-ENC-13).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class SurveySummaryClosedPayload {

    /** Identifier of the cohort course. */
    @JsonProperty("course_id")
    @JsonAlias({"courseId"})
    private String courseId;

    /** Total eligible students for the survey. */
    @JsonProperty("eligible_students")
    @JsonAlias({"eligibleStudents"})
    private Integer eligibleStudents;

    /** Total student submissions received. */
    @JsonProperty("submissions")
    private Integer submissions;

    /** Optional CSAT distribution aggregate. */
    @JsonProperty("csat")
    private SurveySummaryCsatPayload csat;

    /** Optional NPS distribution aggregate. */
    @JsonProperty("nps")
    private SurveySummaryNpsPayload nps;
}
