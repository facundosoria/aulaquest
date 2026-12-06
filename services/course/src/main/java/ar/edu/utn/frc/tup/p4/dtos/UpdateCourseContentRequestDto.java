package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * At least one field is required; the fields not sent are kept.
 */

@Schema(name = "UpdateCourseContentRequest", description = "At least one field is required; the fields not sent are kept.")
@JsonTypeName("UpdateCourseContentRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateCourseContentRequestDto {

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  public UpdateCourseContentRequestDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * New title shown to students.
   * @return title
  */
  @Size(min = 1, max = 200) 
  @Schema(name = "title", description = "New title shown to students.", required = false)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public UpdateCourseContentRequestDto description(String description) {
    this.description = description;
    return this;
  }

  /**
   * New description shown with the content. An empty text clears it.
   * @return description
  */
  @Size(max = 2000) 
  @Schema(name = "description", description = "New description shown with the content. An empty text clears it.", required = false)
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    UpdateCourseContentRequestDto updateCourseContentRequest = (UpdateCourseContentRequestDto) o;
    return Objects.equals(this.title, updateCourseContentRequest.title) &&
        Objects.equals(this.description, updateCourseContentRequest.description);
  }

  @Override
  public int hashCode() {
    return Objects.hash(title, description);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateCourseContentRequestDto {\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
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

