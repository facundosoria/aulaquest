package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterValueDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseParameterConfigurationResponseDto
 */

@JsonTypeName("CourseParameterConfigurationResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseParameterConfigurationResponseDto {

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("revision")
  private Long revision;

  @JsonProperty("parameters")
  @Valid
  private Map<String, CourseParameterValueDto> parameters = new HashMap<>();

  public CourseParameterConfigurationResponseDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @NotNull @Valid 
  @Schema(name = "course_cohort_id", required = true)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public CourseParameterConfigurationResponseDto revision(Long revision) {
    this.revision = revision;
    return this;
  }

  /**
   * Get revision
   * minimum: 0
   * @return revision
  */
  @NotNull @Min(0L) 
  @Schema(name = "revision", required = true)
  public Long getRevision() {
    return revision;
  }

  public void setRevision(Long revision) {
    this.revision = revision;
  }

  public CourseParameterConfigurationResponseDto parameters(Map<String, CourseParameterValueDto> parameters) {
    this.parameters = parameters;
    return this;
  }

  public CourseParameterConfigurationResponseDto putParametersItem(String key, CourseParameterValueDto parametersItem) {
    this.parameters.put(key, parametersItem);
    return this;
  }

  /**
   * Effective values keyed by every active COURSE param_key known at runtime, including dynamic keys.
   * @return parameters
  */
  @NotNull @Valid 
  @Schema(name = "parameters", description = "Effective values keyed by every active COURSE param_key known at runtime, including dynamic keys.", required = true)
  public Map<String, CourseParameterValueDto> getParameters() {
    return parameters;
  }

  public void setParameters(Map<String, CourseParameterValueDto> parameters) {
    this.parameters = parameters;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseParameterConfigurationResponseDto courseParameterConfigurationResponse = (CourseParameterConfigurationResponseDto) o;
    return Objects.equals(this.courseCohortId, courseParameterConfigurationResponse.courseCohortId) &&
        Objects.equals(this.revision, courseParameterConfigurationResponse.revision) &&
        Objects.equals(this.parameters, courseParameterConfigurationResponse.parameters);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseCohortId, revision, parameters);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseParameterConfigurationResponseDto {\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    revision: ").append(toIndentedString(revision)).append("\n");
    sb.append("    parameters: ").append(toIndentedString(parameters)).append("\n");
    sb.append("}");
    return sb.toString();
  }

  /**
   * Convert the given object to string with each line indented by 4 spaces
   * (except the first line).
   */
  private String toIndentedString(Object o) {
    if (o == null) {
      return "null";
    }
    return o.toString().replace("\n", "\n    ");
  }
}

