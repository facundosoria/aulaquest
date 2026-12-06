package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.QuizOptionInputDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * Single-choice question. Unknown properties (for example points or weight) are rejected with 400. 
 */

@Schema(name = "QuizQuestionInput", description = "Single-choice question. Unknown properties (for example points or weight) are rejected with 400. ")
@JsonTypeName("QuizQuestionInput")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class QuizQuestionInputDto {

  @JsonProperty("text")
  private String text;

  @JsonProperty("options")
  @Valid
  private List<QuizOptionInputDto> options = new ArrayList<>();

  public QuizQuestionInputDto text(String text) {
    this.text = text;
    return this;
  }

  /**
   * Get text
   * @return text
  */
  @NotNull @Size(min = 1, max = 1000) 
  @Schema(name = "text", required = true)
  public String getText() {
    return text;
  }

  public void setText(String text) {
    this.text = text;
  }

  public QuizQuestionInputDto options(List<QuizOptionInputDto> options) {
    this.options = options;
    return this;
  }

  public QuizQuestionInputDto addOptionsItem(QuizOptionInputDto optionsItem) {
    this.options.add(optionsItem);
    return this;
  }

  /**
   * Get options
   * @return options
  */
  @NotNull @Valid @Size(min = 2, max = 10) 
  @Schema(name = "options", required = true)
  public List<QuizOptionInputDto> getOptions() {
    return options;
  }

  public void setOptions(List<QuizOptionInputDto> options) {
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
    QuizQuestionInputDto quizQuestionInput = (QuizQuestionInputDto) o;
    return Objects.equals(this.text, quizQuestionInput.text) &&
        Objects.equals(this.options, quizQuestionInput.options);
  }

  @Override
  public int hashCode() {
    return Objects.hash(text, options);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class QuizQuestionInputDto {\n");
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

