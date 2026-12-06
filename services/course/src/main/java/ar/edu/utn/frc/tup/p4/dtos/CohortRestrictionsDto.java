package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.ActivityRestrictionsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionRestrictionsDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * Restriction configurations of a whole cohort.
 */

@Schema(name = "CohortRestrictions", description = "Restriction configurations of a whole cohort.")
@JsonTypeName("CohortRestrictions")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortRestrictionsDto {

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("sections")
  @Valid
  private List<SectionRestrictionsDto> sections = new ArrayList<>();

  @JsonProperty("activities")
  @Valid
  private List<ActivityRestrictionsDto> activities = new ArrayList<>();

  public CohortRestrictionsDto courseCohortId(UUID courseCohortId) {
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

  public CohortRestrictionsDto sections(List<SectionRestrictionsDto> sections) {
    this.sections = sections;
    return this;
  }

  public CohortRestrictionsDto addSectionsItem(SectionRestrictionsDto sectionsItem) {
    this.sections.add(sectionsItem);
    return this;
  }

  /**
   * Get sections
   * @return sections
  */
  @NotNull @Valid 
  @Schema(name = "sections", required = true)
  public List<SectionRestrictionsDto> getSections() {
    return sections;
  }

  public void setSections(List<SectionRestrictionsDto> sections) {
    this.sections = sections;
  }

  public CohortRestrictionsDto activities(List<ActivityRestrictionsDto> activities) {
    this.activities = activities;
    return this;
  }

  public CohortRestrictionsDto addActivitiesItem(ActivityRestrictionsDto activitiesItem) {
    this.activities.add(activitiesItem);
    return this;
  }

  /**
   * Get activities
   * @return activities
  */
  @NotNull @Valid 
  @Schema(name = "activities", required = true)
  public List<ActivityRestrictionsDto> getActivities() {
    return activities;
  }

  public void setActivities(List<ActivityRestrictionsDto> activities) {
    this.activities = activities;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortRestrictionsDto cohortRestrictions = (CohortRestrictionsDto) o;
    return Objects.equals(this.courseCohortId, cohortRestrictions.courseCohortId) &&
        Objects.equals(this.sections, cohortRestrictions.sections) &&
        Objects.equals(this.activities, cohortRestrictions.activities);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseCohortId, sections, activities);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortRestrictionsDto {\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    sections: ").append(toIndentedString(sections)).append("\n");
    sb.append("    activities: ").append(toIndentedString(activities)).append("\n");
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

