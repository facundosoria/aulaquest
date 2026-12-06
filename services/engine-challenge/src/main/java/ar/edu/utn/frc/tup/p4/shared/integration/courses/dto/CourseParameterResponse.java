package ar.edu.utn.frc.tup.p4.shared.integration.courses.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One global COURSE parameter returned by Courses.
 *
 * @param key parameter identifier
 * @param value current JSON value
 * @param version global parameter revision
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseParameterResponse(
        String key,
        Object value,
        Integer version) {
}
