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
 * AnswerSubmissionDto
 */

@JsonTypeName("AnswerSubmission")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AnswerSubmissionDto {

  @JsonProperty("question_id")
  private UUID questionId;

  @JsonProperty("target_professor_id")
  private UUID targetProfessorId;

  @JsonProperty("selected_option")
  private String selectedOption;

  @JsonProperty("numeric_value")
  private Integer numericValue;

  @JsonProperty("text_value")
  private String textValue;

  public AnswerSubmissionDto questionId(UUID questionId) {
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

  public AnswerSubmissionDto targetProfessorId(UUID targetProfessorId) {
    this.targetProfessorId = targetProfessorId;
    return this;
  }

  /**
   * Get targetProfessorId
   * @return targetProfessorId
  */
  @Valid 
  @Schema(name = "target_professor_id", required = false)
  public UUID getTargetProfessorId() {
    return targetProfessorId;
  }

  public void setTargetProfessorId(UUID targetProfessorId) {
    this.targetProfessorId = targetProfessorId;
  }

  public AnswerSubmissionDto selectedOption(String selectedOption) {
    this.selectedOption = selectedOption;
    return this;
  }

  /**
   * Get selectedOption
   * @return selectedOption
  */
  
  @Schema(name = "selected_option", required = false)
  public String getSelectedOption() {
    return selectedOption;
  }

  public void setSelectedOption(String selectedOption) {
    this.selectedOption = selectedOption;
  }

  public AnswerSubmissionDto numericValue(Integer numericValue) {
    this.numericValue = numericValue;
    return this;
  }

  /**
   * Get numericValue
   * @return numericValue
  */
  
  @Schema(name = "numeric_value", required = false)
  public Integer getNumericValue() {
    return numericValue;
  }

  public void setNumericValue(Integer numericValue) {
    this.numericValue = numericValue;
  }

  public AnswerSubmissionDto textValue(String textValue) {
    this.textValue = textValue;
    return this;
  }

  /**
   * Get textValue
   * @return textValue
  */
  
  @Schema(name = "text_value", required = false)
  public String getTextValue() {
    return textValue;
  }

  public void setTextValue(String textValue) {
    this.textValue = textValue;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AnswerSubmissionDto answerSubmission = (AnswerSubmissionDto) o;
    return Objects.equals(this.questionId, answerSubmission.questionId) &&
        Objects.equals(this.targetProfessorId, answerSubmission.targetProfessorId) &&
        Objects.equals(this.selectedOption, answerSubmission.selectedOption) &&
        Objects.equals(this.numericValue, answerSubmission.numericValue) &&
        Objects.equals(this.textValue, answerSubmission.textValue);
  }

  @Override
  public int hashCode() {
    return Objects.hash(questionId, targetProfessorId, selectedOption, numericValue, textValue);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AnswerSubmissionDto {\n");
    sb.append("    questionId: ").append(toIndentedString(questionId)).append("\n");
    sb.append("    targetProfessorId: ").append(toIndentedString(targetProfessorId)).append("\n");
    sb.append("    selectedOption: ").append(toIndentedString(selectedOption)).append("\n");
    sb.append("    numericValue: ").append(toIndentedString(numericValue)).append("\n");
    sb.append("    textValue: ").append(toIndentedString(textValue)).append("\n");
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

