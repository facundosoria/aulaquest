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
 * SurveyTextQuestionInfoDto
 */

@JsonTypeName("SurveyTextQuestionInfo")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SurveyTextQuestionInfoDto {

  @JsonProperty("question_id")
  private UUID questionId;

  @JsonProperty("question_text")
  private String questionText;

  @JsonProperty("order_index")
  private Integer orderIndex;

  @JsonProperty("comments_count")
  private Long commentsCount;

  public SurveyTextQuestionInfoDto questionId(UUID questionId) {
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

  public SurveyTextQuestionInfoDto questionText(String questionText) {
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

  public SurveyTextQuestionInfoDto orderIndex(Integer orderIndex) {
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

  public SurveyTextQuestionInfoDto commentsCount(Long commentsCount) {
    this.commentsCount = commentsCount;
    return this;
  }

  /**
   * Get commentsCount
   * @return commentsCount
  */
  
  @Schema(name = "comments_count", required = false)
  public Long getCommentsCount() {
    return commentsCount;
  }

  public void setCommentsCount(Long commentsCount) {
    this.commentsCount = commentsCount;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SurveyTextQuestionInfoDto surveyTextQuestionInfo = (SurveyTextQuestionInfoDto) o;
    return Objects.equals(this.questionId, surveyTextQuestionInfo.questionId) &&
        Objects.equals(this.questionText, surveyTextQuestionInfo.questionText) &&
        Objects.equals(this.orderIndex, surveyTextQuestionInfo.orderIndex) &&
        Objects.equals(this.commentsCount, surveyTextQuestionInfo.commentsCount);
  }

  @Override
  public int hashCode() {
    return Objects.hash(questionId, questionText, orderIndex, commentsCount);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SurveyTextQuestionInfoDto {\n");
    sb.append("    questionId: ").append(toIndentedString(questionId)).append("\n");
    sb.append("    questionText: ").append(toIndentedString(questionText)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    commentsCount: ").append(toIndentedString(commentsCount)).append("\n");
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

