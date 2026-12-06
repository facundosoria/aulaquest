package ar.edu.utn.frc.tup.p4.reporting.dtos.names;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * The part of the answer of course-service (T02) to
 * GET /api/course/course-cohorts/{id} that names the course, read in
 * snake_case. Everything else in the cohort is ignored.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T02CohortNameDto {

    /** Cohort identifier. */
    private String id;

    /** Name of the course the cohort is an edition of. */
    @JsonProperty("course_base_name")
    private String courseBaseName;
}
