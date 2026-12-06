package ar.edu.utn.frc.tup.p4.shared.integration.courses.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Course cohort details reported by Courses through the API Gateway.
 *
 * @param id cohort identity
 * @param aiEnabled whether AI features are enabled for the cohort
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseCohortResponse(
        UUID id,
        @JsonProperty("ai_enabled")
        Boolean aiEnabled) {
}
