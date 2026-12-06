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
 * Safe student-facing reference to a section required for completion.
 */

@Schema(name = "SectionCompletionPrerequisite", description = "Safe student-facing reference to a section required for completion.")
@JsonTypeName("SectionCompletionPrerequisite")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionCompletionPrerequisiteDto {

  @JsonProperty("section_id")
  private UUID sectionId;

  @JsonProperty("title")
  private String title;

  public SectionCompletionPrerequisiteDto sectionId(UUID sectionId) {
    this.sectionId = sectionId;
    return this;
  }

  /**
   * Get sectionId
   * @return sectionId
  */
  @NotNull @Valid 
  @Schema(name = "section_id", required = true)
  public UUID getSectionId() {
    return sectionId;
  }

  public void setSectionId(UUID sectionId) {
    this.sectionId = sectionId;
  }

  public SectionCompletionPrerequisiteDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Get title
   * @return title
  */
  @NotNull 
  @Schema(name = "title", required = true)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionCompletionPrerequisiteDto sectionCompletionPrerequisite = (SectionCompletionPrerequisiteDto) o;
    return Objects.equals(this.sectionId, sectionCompletionPrerequisite.sectionId) &&
        Objects.equals(this.title, sectionCompletionPrerequisite.title);
  }

  @Override
  public int hashCode() {
    return Objects.hash(sectionId, title);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionCompletionPrerequisiteDto {\n");
    sb.append("    sectionId: ").append(toIndentedString(sectionId)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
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

