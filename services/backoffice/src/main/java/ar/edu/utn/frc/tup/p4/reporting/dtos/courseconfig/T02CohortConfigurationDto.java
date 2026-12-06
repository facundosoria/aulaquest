package ar.edu.utn.frc.tup.p4.reporting.dtos.courseconfig;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Map;

/**
 * Effective configuration of a cohort answered by course-service (T02), read in
 * snake_case. Shape assumed until T02 publishes it (tpi-course#159): the course
 * parameters by key, each one already resolved against the global default.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T02CohortConfigurationDto {

    /** Cohort the configuration belongs to. */
    @JsonProperty("course_cohort_id")
    private String courseCohortId;

    /** Course parameters by key, e.g. "PAR-12". */
    private Map<String, T02CohortParameterDto> parameters;
}
