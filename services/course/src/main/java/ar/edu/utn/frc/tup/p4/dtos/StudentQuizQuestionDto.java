package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.StudentQuizOptionDto;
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
 * Question shown to a student. It never carries the answer key.
 */

@Schema(name = "StudentQuizQuestion", description = "Question shown to a student. It never carries the answer key.")
@JsonTypeName("StudentQuizQuestion")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StudentQuizQuestionDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("text")
  private String text;

  @JsonProperty("options")
  @Valid
  private List<StudentQuizOptionDto> options = null;

  public StudentQuizQuestionDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @Valid 
  @Schema(name = "id", required = false)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public StudentQuizQuestionDto text(String text) {
    this.text = text;
    return this;
  }

  /**
   * Get text
   * @return text
  */
  
  @Schema(name = "text", required = false)
  public String getText() {
    return text;
  }

  public void setText(String text) {
    this.text = text;
  }

  public StudentQuizQuestionDto options(List<StudentQuizOptionDto> options) {
    this.options = options;
    return this;
  }

  public StudentQuizQuestionDto addOptionsItem(StudentQuizOptionDto optionsItem) {
    if (this.options == null) {
      this.options = new ArrayList<>();
    }
    this.options.add(optionsItem);
    return this;
  }

  /**
   * Get options
   * @return options
  */
  @Valid 
  @Schema(name = "options", required = false)
  public List<StudentQuizOptionDto> getOptions() {
    return options;
  }

  public void setOptions(List<StudentQuizOptionDto> options) {
    this.options = options;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    StudentQuizQuestionDto studentQuizQuestion = (StudentQuizQuestionDto) o;
    return Objects.equals(this.id, studentQuizQuestion.id) &&
        Objects.equals(this.text, studentQuizQuestion.text) &&
        Objects.equals(this.options, studentQuizQuestion.options);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, text, options);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StudentQuizQuestionDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    text: ").append(toIndentedString(text)).append("\n");
    sb.append("    options: ").append(toIndentedString(options)).append("\n");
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

