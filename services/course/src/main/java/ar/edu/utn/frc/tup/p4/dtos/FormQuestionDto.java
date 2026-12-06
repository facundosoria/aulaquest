package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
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
 * FormQuestionDto
 */

@JsonTypeName("FormQuestion")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class FormQuestionDto {

  @JsonProperty("question_id")
  private UUID questionId;

  @JsonProperty("question_text")
  private String questionText;

  @JsonProperty("question_type")
  private SurveyQuestionTypeDto questionType;

  @JsonProperty("required")
  private Boolean required;

  @JsonProperty("order_index")
  private Integer orderIndex;

  @JsonProperty("available_options")
  @Valid
  private List<String> availableOptions = null;

  public FormQuestionDto questionId(UUID questionId) {
    this.questionId = questionId;
    return this;
  }

  /**
   * Get questionId
   * @return questionId
  */
  @Valid 
  @Schema(name = "question_id", required = false)
  public UUID getQuestionId() {
    return questionId;
  }

  public void setQuestionId(UUID questionId) {
    this.questionId = questionId;
  }

  public FormQuestionDto questionText(String questionText) {
    this.questionText = questionText;
    return this;
  }

  /**
   * Get questionText
   * @return questionText
  */
  
  @Schema(name = "question_text", required = false)
  public String getQuestionText() {
    return questionText;
  }

  public void setQuestionText(String questionText) {
    this.questionText = questionText;
  }

  public FormQuestionDto questionType(SurveyQuestionTypeDto questionType) {
    this.questionType = questionType;
    return this;
  }

  /**
   * Get questionType
   * @return questionType
  */
  @Valid 
  @Schema(name = "question_type", required = false)
  public SurveyQuestionTypeDto getQuestionType() {
    return questionType;
  }

  public void setQuestionType(SurveyQuestionTypeDto questionType) {
    this.questionType = questionType;
  }

  public FormQuestionDto required(Boolean required) {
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

  public FormQuestionDto orderIndex(Integer orderIndex) {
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

  public FormQuestionDto availableOptions(List<String> availableOptions) {
    this.availableOptions = availableOptions;
    return this;
  }

  public FormQuestionDto addAvailableOptionsItem(String availableOptionsItem) {
    if (this.availableOptions == null) {
      this.availableOptions = new ArrayList<>();
    }
    this.availableOptions.add(availableOptionsItem);
    return this;
  }

  /**
   * Get availableOptions
   * @return availableOptions
  */
  
  @Schema(name = "available_options", required = false)
  public List<String> getAvailableOptions() {
    return availableOptions;
  }

  public void setAvailableOptions(List<String> availableOptions) {
    this.availableOptions = availableOptions;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    FormQuestionDto formQuestion = (FormQuestionDto) o;
    return Objects.equals(this.questionId, formQuestion.questionId) &&
        Objects.equals(this.questionText, formQuestion.questionText) &&
        Objects.equals(this.questionType, formQuestion.questionType) &&
        Objects.equals(this.required, formQuestion.required) &&
        Objects.equals(this.orderIndex, formQuestion.orderIndex) &&
        Objects.equals(this.availableOptions, formQuestion.availableOptions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(questionId, questionText, questionType, required, orderIndex, availableOptions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class FormQuestionDto {\n");
    sb.append("    questionId: ").append(toIndentedString(questionId)).append("\n");
    sb.append("    questionText: ").append(toIndentedString(questionText)).append("\n");
    sb.append("    questionType: ").append(toIndentedString(questionType)).append("\n");
    sb.append("    required: ").append(toIndentedString(required)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    availableOptions: ").append(toIndentedString(availableOptions)).append("\n");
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

