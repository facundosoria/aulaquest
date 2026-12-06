package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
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
 * UpdateQuestionRequestDto
 */

@JsonTypeName("UpdateQuestionRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateQuestionRequestDto {

  @JsonProperty("question_text")
  private String questionText;

  @JsonProperty("question_type")
  private SurveyQuestionTypeDto questionType;

  @JsonProperty("required")
  private Boolean required;

  @JsonProperty("order_index")
  private Integer orderIndex;

  public UpdateQuestionRequestDto questionText(String questionText) {
    this.questionText = questionText;
    return this;
  }

  /**
   * Get questionText
   * @return questionText
  */
  @NotNull @Size(max = 1000) 
  @Schema(name = "question_text", required = true)
  public String getQuestionText() {
    return questionText;
  }

  public void setQuestionText(String questionText) {
    this.questionText = questionText;
  }

  public UpdateQuestionRequestDto questionType(SurveyQuestionTypeDto questionType) {
    this.questionType = questionType;
    return this;
  }

  /**
   * Get questionType
   * @return questionType
  */
  @NotNull @Valid 
  @Schema(name = "question_type", required = true)
  public SurveyQuestionTypeDto getQuestionType() {
    return questionType;
  }

  public void setQuestionType(SurveyQuestionTypeDto questionType) {
    this.questionType = questionType;
  }

  public UpdateQuestionRequestDto required(Boolean required) {
    this.required = required;
    return this;
  }

  /**
   * Get required
   * @return required
  */
  
  @Schema(name = "required", required = false)
  public Boolean getRequired() {
    return required;
  }

  public void setRequired(Boolean required) {
    this.required = required;
  }

  public UpdateQuestionRequestDto orderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
    return this;
  }

  /**
   * Get orderIndex
   * @return orderIndex
  */
  
  @Schema(name = "order_index", required = false)
  public Integer getOrderIndex() {
    return orderIndex;
  }

  public void setOrderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    UpdateQuestionRequestDto updateQuestionRequest = (UpdateQuestionRequestDto) o;
    return Objects.equals(this.questionText, updateQuestionRequest.questionText) &&
        Objects.equals(this.questionType, updateQuestionRequest.questionType) &&
        Objects.equals(this.required, updateQuestionRequest.required) &&
        Objects.equals(this.orderIndex, updateQuestionRequest.orderIndex);
  }

  @Override
  public int hashCode() {
    return Objects.hash(questionText, questionType, required, orderIndex);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateQuestionRequestDto {\n");
    sb.append("    questionText: ").append(toIndentedString(questionText)).append("\n");
    sb.append("    questionType: ").append(toIndentedString(questionType)).append("\n");
    sb.append("    required: ").append(toIndentedString(required)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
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

