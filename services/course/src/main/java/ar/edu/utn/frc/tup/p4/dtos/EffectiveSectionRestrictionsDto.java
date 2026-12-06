package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * Restriction configuration of a section and each of its ancestors, ordered from the section itself up to the outermost parent. Access requires every level to allow the student.
 */

@Schema(name = "EffectiveSectionRestrictions", description = "Restriction configuration of a section and each of its ancestors, ordered from the section itself up to the outermost parent. Access requires every level to allow the student.")
@JsonTypeName("EffectiveSectionRestrictions")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class EffectiveSectionRestrictionsDto {

  @JsonProperty("course_section_id")
  private UUID courseSectionId;

  @JsonProperty("levels")
  @Valid
  private List<SectionRestrictionsDto> levels = new ArrayList<>();

  public EffectiveSectionRestrictionsDto courseSectionId(UUID courseSectionId) {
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

  public EffectiveSectionRestrictionsDto levels(List<SectionRestrictionsDto> levels) {
    this.levels = levels;
    return this;
  }

  public EffectiveSectionRestrictionsDto addLevelsItem(SectionRestrictionsDto levelsItem) {
    this.levels.add(levelsItem);
    return this;
  }

  /**
   * Get levels
   * @return levels
  */
  @NotNull @Valid @Size(min = 1) 
  @Schema(name = "levels", required = true)
  public List<SectionRestrictionsDto> getLevels() {
    return levels;
  }

  public void setLevels(List<SectionRestrictionsDto> levels) {
    this.levels = levels;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    EffectiveSectionRestrictionsDto effectiveSectionRestrictions = (EffectiveSectionRestrictionsDto) o;
    return Objects.equals(this.courseSectionId, effectiveSectionRestrictions.courseSectionId) &&
        Objects.equals(this.levels, effectiveSectionRestrictions.levels);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseSectionId, levels);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class EffectiveSectionRestrictionsDto {\n");
    sb.append("    courseSectionId: ").append(toIndentedString(courseSectionId)).append("\n");
    sb.append("    levels: ").append(toIndentedString(levels)).append("\n");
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

