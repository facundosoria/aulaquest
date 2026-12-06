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
 * Answer option of a question. Unknown properties (for example points or weight) are rejected with 400. 
 */

@Schema(name = "QuizOptionInput", description = "Answer option of a question. Unknown properties (for example points or weight) are rejected with 400. ")
@JsonTypeName("QuizOptionInput")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class QuizOptionInputDto {

  @JsonProperty("text")
  private String text;

  @JsonProperty("is_correct")
  private Boolean isCorrect;

  public QuizOptionInputDto text(String text) {
    this.text = text;
    return this;
  }

  /**
   * Get text
   * @return text
  */
  @NotNull @Size(min = 1, max = 500) 
  @Schema(name = "text", required = true)
  public String getText() {
    return text;
  }

  public void setText(String text) {
    this.text = text;
  }

  public QuizOptionInputDto isCorrect(Boolean isCorrect) {
    this.isCorrect = isCorrect;
    return this;
  }

  /**
   * Exactly one option per question must be correct.
   * @return isCorrect
  */
  @NotNull 
  @Schema(name = "is_correct", description = "Exactly one option per question must be correct.", required = true)
  public Boolean getIsCorrect() {
    return isCorrect;
  }

  public void setIsCorrect(Boolean isCorrect) {
    this.isCorrect = isCorrect;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    QuizOptionInputDto quizOptionInput = (QuizOptionInputDto) o;
    return Objects.equals(this.text, quizOptionInput.text) &&
        Objects.equals(this.isCorrect, quizOptionInput.isCorrect);
  }

  @Override
  public int hashCode() {
    return Objects.hash(text, isCorrect);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class QuizOptionInputDto {\n");
    sb.append("    text: ").append(toIndentedString(text)).append("\n");
    sb.append("    isCorrect: ").append(toIndentedString(isCorrect)).append("\n");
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

