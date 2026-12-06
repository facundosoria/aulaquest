package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseParameterEffectiveValueAllOfDto
 */

@JsonTypeName("CourseParameterEffectiveValue_allOf")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseParameterEffectiveValueAllOfDto {

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("key")
  private String key;

  @JsonProperty("configuration_revision")
  private Long configurationRevision;

  public CourseParameterEffectiveValueAllOfDto courseCohortId(UUID courseCohortId) {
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

  public CourseParameterEffectiveValueAllOfDto key(String key) {
    this.key = key;
    return this;
  }

  /**
   * Get key
   * @return key
  */
  @NotNull 
  @Schema(name = "key", required = true)
  public String getKey() {
    return key;
  }

  public void setKey(String key) {
    this.key = key;
  }

  public CourseParameterEffectiveValueAllOfDto configurationRevision(Long configurationRevision) {
    this.configurationRevision = configurationRevision;
    return this;
  }

  /**
   * Get configurationRevision
   * @return configurationRevision
  */
  @NotNull 
  @Schema(name = "configuration_revision", required = true)
  public Long getConfigurationRevision() {
    return configurationRevision;
  }

  public void setConfigurationRevision(Long configurationRevision) {
    this.configurationRevision = configurationRevision;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseParameterEffectiveValueAllOfDto courseParameterEffectiveValueAllOf = (CourseParameterEffectiveValueAllOfDto) o;
    return Objects.equals(this.courseCohortId, courseParameterEffectiveValueAllOf.courseCohortId) &&
        Objects.equals(this.key, courseParameterEffectiveValueAllOf.key) &&
        Objects.equals(this.configurationRevision, courseParameterEffectiveValueAllOf.configurationRevision);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseCohortId, key, configurationRevision);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseParameterEffectiveValueAllOfDto {\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    key: ").append(toIndentedString(key)).append("\n");
    sb.append("    configurationRevision: ").append(toIndentedString(configurationRevision)).append("\n");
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

