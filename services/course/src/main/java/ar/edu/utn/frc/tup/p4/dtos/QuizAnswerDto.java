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
 * QuizAnswerDto
 */

@JsonTypeName("QuizAnswer")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class QuizAnswerDto {

  @JsonProperty("question_id")
  private UUID questionId;

  @JsonProperty("option_id")
  private UUID optionId;

  public QuizAnswerDto questionId(UUID questionId) {
    this.questionId = questionId;
    return this;
  }

  /**
   * Get questionId
   * @return questionId
  */
  @NotNull @Valid 
  @Schema(name = "question_id", required = true)
  public UUID getQuestionId() {
    return questionId;
  }

  public void setQuestionId(UUID questionId) {
    this.questionId = questionId;
  }

  public QuizAnswerDto optionId(UUID optionId) {
    this.optionId = optionId;
    return this;
  }

  /**
   * Get optionId
   * @return optionId
  */
  @NotNull @Valid 
  @Schema(name = "option_id", required = true)
  public UUID getOptionId() {
    return optionId;
  }

  public void setOptionId(UUID optionId) {
    this.optionId = optionId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    QuizAnswerDto quizAnswer = (QuizAnswerDto) o;
    return Objects.equals(this.questionId, quizAnswer.questionId) &&
        Objects.equals(this.optionId, quizAnswer.optionId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(questionId, optionId);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class QuizAnswerDto {\n");
    sb.append("    questionId: ").append(toIndentedString(questionId)).append("\n");
    sb.append("    optionId: ").append(toIndentedString(optionId)).append("\n");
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

