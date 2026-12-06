package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * QuestionDistributionDto
 */

@JsonTypeName("QuestionDistribution")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class QuestionDistributionDto {

  @JsonProperty("question_id")
  private UUID questionId;

  @JsonProperty("question_text")
  private String questionText;

  @JsonProperty("question_type")
  private SurveyQuestionTypeDto questionType;

  @JsonProperty("total_answers")
  private Long totalAnswers;

  @JsonProperty("option_counts")
  @Valid
  private Map<String, Long> optionCounts = null;

  @JsonProperty("option_percentages")
  @Valid
  private Map<String, Double> optionPercentages = null;

  @JsonProperty("favorable_percentage")
  private Double favorablePercentage;

  public QuestionDistributionDto questionId(UUID questionId) {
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

  public QuestionDistributionDto questionText(String questionText) {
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

  public QuestionDistributionDto questionType(SurveyQuestionTypeDto questionType) {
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

  public QuestionDistributionDto totalAnswers(Long totalAnswers) {
    this.totalAnswers = totalAnswers;
    return this;
  }

  /**
   * Get totalAnswers
   * @return totalAnswers
  */
  
  @Schema(name = "total_answers", required = false)
  public Long getTotalAnswers() {
    return totalAnswers;
  }

  public void setTotalAnswers(Long totalAnswers) {
    this.totalAnswers = totalAnswers;
  }

  public QuestionDistributionDto optionCounts(Map<String, Long> optionCounts) {
    this.optionCounts = optionCounts;
    return this;
  }

  public QuestionDistributionDto putOptionCountsItem(String key, Long optionCountsItem) {
    if (this.optionCounts == null) {
      this.optionCounts = new HashMap<>();
    }
    this.optionCounts.put(key, optionCountsItem);
    return this;
  }

  /**
   * Get optionCounts
   * @return optionCounts
  */
  
  @Schema(name = "option_counts", required = false)
  public Map<String, Long> getOptionCounts() {
    return optionCounts;
  }

  public void setOptionCounts(Map<String, Long> optionCounts) {
    this.optionCounts = optionCounts;
  }

  public QuestionDistributionDto optionPercentages(Map<String, Double> optionPercentages) {
    this.optionPercentages = optionPercentages;
    return this;
  }

  public QuestionDistributionDto putOptionPercentagesItem(String key, Double optionPercentagesItem) {
    if (this.optionPercentages == null) {
      this.optionPercentages = new HashMap<>();
    }
    this.optionPercentages.put(key, optionPercentagesItem);
    return this;
  }

  /**
   * Get optionPercentages
   * @return optionPercentages
  */
  
  @Schema(name = "option_percentages", required = false)
  public Map<String, Double> getOptionPercentages() {
    return optionPercentages;
  }

  public void setOptionPercentages(Map<String, Double> optionPercentages) {
    this.optionPercentages = optionPercentages;
  }

  public QuestionDistributionDto favorablePercentage(Double favorablePercentage) {
    this.favorablePercentage = favorablePercentage;
    return this;
  }

  /**
   * Get favorablePercentage
   * @return favorablePercentage
  */
  
  @Schema(name = "favorable_percentage", required = false)
  public Double getFavorablePercentage() {
    return favorablePercentage;
  }

  public void setFavorablePercentage(Double favorablePercentage) {
    this.favorablePercentage = favorablePercentage;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    QuestionDistributionDto questionDistribution = (QuestionDistributionDto) o;
    return Objects.equals(this.questionId, questionDistribution.questionId) &&
        Objects.equals(this.questionText, questionDistribution.questionText) &&
        Objects.equals(this.questionType, questionDistribution.questionType) &&
        Objects.equals(this.totalAnswers, questionDistribution.totalAnswers) &&
        Objects.equals(this.optionCounts, questionDistribution.optionCounts) &&
        Objects.equals(this.optionPercentages, questionDistribution.optionPercentages) &&
        Objects.equals(this.favorablePercentage, questionDistribution.favorablePercentage);
  }

  @Override
  public int hashCode() {
    return Objects.hash(questionId, questionText, questionType, totalAnswers, optionCounts, optionPercentages, favorablePercentage);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class QuestionDistributionDto {\n");
    sb.append("    questionId: ").append(toIndentedString(questionId)).append("\n");
    sb.append("    questionText: ").append(toIndentedString(questionText)).append("\n");
    sb.append("    questionType: ").append(toIndentedString(questionType)).append("\n");
    sb.append("    totalAnswers: ").append(toIndentedString(totalAnswers)).append("\n");
    sb.append("    optionCounts: ").append(toIndentedString(optionCounts)).append("\n");
    sb.append("    optionPercentages: ").append(toIndentedString(optionPercentages)).append("\n");
    sb.append("    favorablePercentage: ").append(toIndentedString(favorablePercentage)).append("\n");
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

