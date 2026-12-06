package ar.edu.utn.frc.tup.p4.shared.integration.courses.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;
import java.util.UUID;

/**
 * Complete effective configuration returned by Courses in one read.
 *
 * @param courseCohortId resolved cohort
 * @param revision cohort configuration revision
 * @param parameters effective values indexed by key
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseConfigurationResponse(
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,
        Long revision,
        Map<String, ParameterValue> parameters) {

    /**
     * Effective value with its current global version.
     *
     * @param value resolved value, never merged locally
     * @param globalVersion current global parameter version
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ParameterValue(
            Object value,
            @JsonProperty("global_version")
            Integer globalVersion) {
    }
}
