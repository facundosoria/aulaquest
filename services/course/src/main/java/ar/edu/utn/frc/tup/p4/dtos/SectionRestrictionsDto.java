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
 * Restriction configuration exposed for one section identifier.
 */

@Schema(name = "SectionRestrictions", description = "Restriction configuration exposed for one section identifier.")
@JsonTypeName("SectionRestrictions")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionRestrictionsDto {

  @JsonProperty("course_section_id")
  private UUID courseSectionId;

  @JsonProperty("restriction")
  private SectionRestrictionConfigurationDto restriction;

  public SectionRestrictionsDto courseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
    return this;
  }

  /**
   * Get courseSectionId
   * @return courseSectionId
  */
  @NotNull @Valid 
  @Schema(name = "course_section_id", required = true)
  public UUID getCourseSectionId() {
    return courseSectionId;
  }

  public void setCourseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
  }

  public SectionRestrictionsDto restriction(SectionRestrictionConfigurationDto restriction) {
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
    SectionRestrictionsDto sectionRestrictions = (SectionRestrictionsDto) o;
    return Objects.equals(this.courseSectionId, sectionRestrictions.courseSectionId) &&
        Objects.equals(this.restriction, sectionRestrictions.restriction);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseSectionId, restriction);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionRestrictionsDto {\n");
    sb.append("    courseSectionId: ").append(toIndentedString(courseSectionId)).append("\n");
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

