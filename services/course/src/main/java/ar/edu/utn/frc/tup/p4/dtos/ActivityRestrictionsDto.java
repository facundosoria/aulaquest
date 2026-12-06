package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SectionRestrictionConfigurationDto;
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
 * Restriction configuration exposed for one activity identifier.
 */

@Schema(name = "ActivityRestrictions", description = "Restriction configuration exposed for one activity identifier.")
@JsonTypeName("ActivityRestrictions")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ActivityRestrictionsDto {

  @JsonProperty("course_activity_id")
  private UUID courseActivityId;

  @JsonProperty("restriction")
  private SectionRestrictionConfigurationDto restriction;

  public ActivityRestrictionsDto courseActivityId(UUID courseActivityId) {
    this.courseActivityId = courseActivityId;
    return this;
  }

  /**
   * Get courseActivityId
   * @return courseActivityId
  */
  @NotNull @Valid 
  @Schema(name = "course_activity_id", required = true)
  public UUID getCourseActivityId() {
    return courseActivityId;
  }

  public void setCourseActivityId(UUID courseActivityId) {
    this.courseActivityId = courseActivityId;
  }

  public ActivityRestrictionsDto restriction(SectionRestrictionConfigurationDto restriction) {
    this.restriction = restriction;
    return this;
  }

  /**
   * Get restriction
   * @return restriction
  */
  @NotNull @Valid 
  @Schema(name = "restriction", required = true)
  public SectionRestrictionConfigurationDto getRestriction() {
    return restriction;
  }

  public void setRestriction(SectionRestrictionConfigurationDto restriction) {
    this.restriction = restriction;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ActivityRestrictionsDto activityRestrictions = (ActivityRestrictionsDto) o;
    return Objects.equals(this.courseActivityId, activityRestrictions.courseActivityId) &&
        Objects.equals(this.restriction, activityRestrictions.restriction);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseActivityId, restriction);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ActivityRestrictionsDto {\n");
    sb.append("    courseActivityId: ").append(toIndentedString(courseActivityId)).append("\n");
    sb.append("    restriction: ").append(toIndentedString(restriction)).append("\n");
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

