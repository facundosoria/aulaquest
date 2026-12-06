package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.NpsMetricsDto;
import ar.edu.utn.frc.tup.p4.dtos.QuestionDistributionDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyTextQuestionInfoDto;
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
 * GeneralSurveyAnalyticsDto
 */

@JsonTypeName("GeneralSurveyAnalytics")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class GeneralSurveyAnalyticsDto {

  @JsonProperty("cohort_id")
  private UUID cohortId;

  @JsonProperty("survey_id")
  private UUID surveyId;

  @JsonProperty("subject_name")
  private String subjectName;

  @JsonProperty("total_eligible_students")
  private Long totalEligibleStudents;

  @JsonProperty("total_submissions_received")
  private Long totalSubmissionsReceived;

  @JsonProperty("participation_rate_percentage")
  private Double participationRatePercentage;

  @JsonProperty("nps_metrics")
  private NpsMetricsDto npsMetrics;

  @JsonProperty("question_distributions")
  @Valid
  private List<QuestionDistributionDto> questionDistributions = null;

  @JsonProperty("text_questions")
  @Valid
  private List<SurveyTextQuestionInfoDto> textQuestions = null;

  public GeneralSurveyAnalyticsDto cohortId(UUID cohortId) {
    this.cohortId = cohortId;
    return this;
  }

  /**
   * Get cohortId
   * @return cohortId
  */
  @Valid 
  @Schema(name = "cohort_id", required = false)
  public UUID getCohortId() {
    return cohortId;
  }

  public void setCohortId(UUID cohortId) {
    this.cohortId = cohortId;
  }

  public GeneralSurveyAnalyticsDto surveyId(UUID surveyId) {
    this.surveyId = surveyId;
    return this;
  }

  /**
   * Get surveyId
   * @return surveyId
  */
  @Valid 
  @Schema(name = "survey_id", required = false)
  public UUID getSurveyId() {
    return surveyId;
  }

  public void setSurveyId(UUID surveyId) {
    this.surveyId = surveyId;
  }

  public GeneralSurveyAnalyticsDto subjectName(String subjectName) {
    this.subjectName = subjectName;
    return this;
  }

  /**
   * Get subjectName
   * @return subjectName
  */
  
  @Schema(name = "subject_name", required = false)
  public String getSubjectName() {
    return subjectName;
  }

  public void setSubjectName(String subjectName) {
    this.subjectName = subjectName;
  }

  public GeneralSurveyAnalyticsDto totalEligibleStudents(Long totalEligibleStudents) {
    this.totalEligibleStudents = totalEligibleStudents;
    return this;
  }

  /**
   * Get totalEligibleStudents
   * @return totalEligibleStudents
  */
  
  @Schema(name = "total_eligible_students", required = false)
  public Long getTotalEligibleStudents() {
    return totalEligibleStudents;
  }

  public void setTotalEligibleStudents(Long totalEligibleStudents) {
    this.totalEligibleStudents = totalEligibleStudents;
  }

  public GeneralSurveyAnalyticsDto totalSubmissionsReceived(Long totalSubmissionsReceived) {
    this.totalSubmissionsReceived = totalSubmissionsReceived;
    return this;
  }

  /**
   * Get totalSubmissionsReceived
   * @return totalSubmissionsReceived
  */
  
  @Schema(name = "total_submissions_received", required = false)
  public Long getTotalSubmissionsReceived() {
    return totalSubmissionsReceived;
  }

  public void setTotalSubmissionsReceived(Long totalSubmissionsReceived) {
    this.totalSubmissionsReceived = totalSubmissionsReceived;
  }

  public GeneralSurveyAnalyticsDto participationRatePercentage(Double participationRatePercentage) {
    this.participationRatePercentage = participationRatePercentage;
    return this;
  }

  /**
   * Get participationRatePercentage
   * @return participationRatePercentage
  */
  
  @Schema(name = "participation_rate_percentage", required = false)
  public Double getParticipationRatePercentage() {
    return participationRatePercentage;
  }

  public void setParticipationRatePercentage(Double participationRatePercentage) {
    this.participationRatePercentage = participationRatePercentage;
  }

  public GeneralSurveyAnalyticsDto npsMetrics(NpsMetricsDto npsMetrics) {
    this.npsMetrics = npsMetrics;
    return this;
  }

  /**
   * Get npsMetrics
   * @return npsMetrics
  */
  @Valid 
  @Schema(name = "nps_metrics", required = false)
  public NpsMetricsDto getNpsMetrics() {
    return npsMetrics;
  }

  public void setNpsMetrics(NpsMetricsDto npsMetrics) {
    this.npsMetrics = npsMetrics;
  }

  public GeneralSurveyAnalyticsDto questionDistributions(List<QuestionDistributionDto> questionDistributions) {
    this.questionDistributions = questionDistributions;
    return this;
  }

  public GeneralSurveyAnalyticsDto addQuestionDistributionsItem(QuestionDistributionDto questionDistributionsItem) {
    if (this.questionDistributions == null) {
      this.questionDistributions = new ArrayList<>();
    }
    this.questionDistributions.add(questionDistributionsItem);
    return this;
  }

  /**
   * Get questionDistributions
   * @return questionDistributions
  */
  @Valid 
  @Schema(name = "question_distributions", required = false)
  public List<QuestionDistributionDto> getQuestionDistributions() {
    return questionDistributions;
  }

  public void setQuestionDistributions(List<QuestionDistributionDto> questionDistributions) {
    this.questionDistributions = questionDistributions;
  }

  public GeneralSurveyAnalyticsDto textQuestions(List<SurveyTextQuestionInfoDto> textQuestions) {
    this.textQuestions = textQuestions;
    return this;
  }

  public GeneralSurveyAnalyticsDto addTextQuestionsItem(SurveyTextQuestionInfoDto textQuestionsItem) {
    if (this.textQuestions == null) {
      this.textQuestions = new ArrayList<>();
    }
    this.textQuestions.add(textQuestionsItem);
    return this;
  }

  /**
   * Get textQuestions
   * @return textQuestions
  */
  @Valid 
  @Schema(name = "text_questions", required = false)
  public List<SurveyTextQuestionInfoDto> getTextQuestions() {
    return textQuestions;
  }

  public void setTextQuestions(List<SurveyTextQuestionInfoDto> textQuestions) {
    this.textQuestions = textQuestions;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    GeneralSurveyAnalyticsDto generalSurveyAnalytics = (GeneralSurveyAnalyticsDto) o;
    return Objects.equals(this.cohortId, generalSurveyAnalytics.cohortId) &&
        Objects.equals(this.surveyId, generalSurveyAnalytics.surveyId) &&
        Objects.equals(this.subjectName, generalSurveyAnalytics.subjectName) &&
        Objects.equals(this.totalEligibleStudents, generalSurveyAnalytics.totalEligibleStudents) &&
        Objects.equals(this.totalSubmissionsReceived, generalSurveyAnalytics.totalSubmissionsReceived) &&
        Objects.equals(this.participationRatePercentage, generalSurveyAnalytics.participationRatePercentage) &&
        Objects.equals(this.npsMetrics, generalSurveyAnalytics.npsMetrics) &&
        Objects.equals(this.questionDistributions, generalSurveyAnalytics.questionDistributions) &&
        Objects.equals(this.textQuestions, generalSurveyAnalytics.textQuestions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(cohortId, surveyId, subjectName, totalEligibleStudents, totalSubmissionsReceived, participationRatePercentage, npsMetrics, questionDistributions, textQuestions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class GeneralSurveyAnalyticsDto {\n");
    sb.append("    cohortId: ").append(toIndentedString(cohortId)).append("\n");
    sb.append("    surveyId: ").append(toIndentedString(surveyId)).append("\n");
    sb.append("    subjectName: ").append(toIndentedString(subjectName)).append("\n");
    sb.append("    totalEligibleStudents: ").append(toIndentedString(totalEligibleStudents)).append("\n");
    sb.append("    totalSubmissionsReceived: ").append(toIndentedString(totalSubmissionsReceived)).append("\n");
    sb.append("    participationRatePercentage: ").append(toIndentedString(participationRatePercentage)).append("\n");
    sb.append("    npsMetrics: ").append(toIndentedString(npsMetrics)).append("\n");
    sb.append("    questionDistributions: ").append(toIndentedString(questionDistributions)).append("\n");
    sb.append("    textQuestions: ").append(toIndentedString(textQuestions)).append("\n");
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

