package ar.edu.utn.frc.tup.p4.shared.integration.courses.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Whether Courses enables Git operations for a cohort.
 * @param enabled whether Git operations are enabled for the cohort
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseGitConfigResponse(Boolean enabled) {
}
