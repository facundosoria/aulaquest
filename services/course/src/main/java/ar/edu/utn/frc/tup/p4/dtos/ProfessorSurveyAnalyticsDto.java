package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorEvaluationDto;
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
 * ProfessorSurveyAnalyticsDto
 */

@JsonTypeName("ProfessorSurveyAnalytics")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ProfessorSurveyAnalyticsDto {

  @JsonProperty("cohort_id")
  private UUID cohortId;

  @JsonProperty("survey_id")
  private UUID surveyId;

  @JsonProperty("evaluations")
  @Valid
  private List<ProfessorEvaluationDto> evaluations = null;

  public ProfessorSurveyAnalyticsDto cohortId(UUID cohortId) {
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

  public ProfessorSurveyAnalyticsDto surveyId(UUID surveyId) {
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

  public ProfessorSurveyAnalyticsDto evaluations(List<ProfessorEvaluationDto> evaluations) {
    this.evaluations = evaluations;
    return this;
  }

  public ProfessorSurveyAnalyticsDto addEvaluationsItem(ProfessorEvaluationDto evaluationsItem) {
    if (this.evaluations == null) {
      this.evaluations = new ArrayList<>();
    }
    this.evaluations.add(evaluationsItem);
    return this;
  }

  /**
   * Get evaluations
   * @return evaluations
  */
  @Valid 
  @Schema(name = "evaluations", required = false)
  public List<ProfessorEvaluationDto> getEvaluations() {
    return evaluations;
  }

  public void setEvaluations(List<ProfessorEvaluationDto> evaluations) {
    this.evaluations = evaluations;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ProfessorSurveyAnalyticsDto professorSurveyAnalytics = (ProfessorSurveyAnalyticsDto) o;
    return Objects.equals(this.cohortId, professorSurveyAnalytics.cohortId) &&
        Objects.equals(this.surveyId, professorSurveyAnalytics.surveyId) &&
        Objects.equals(this.evaluations, professorSurveyAnalytics.evaluations);
  }

  @Override
  public int hashCode() {
    return Objects.hash(cohortId, surveyId, evaluations);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ProfessorSurveyAnalyticsDto {\n");
    sb.append("    cohortId: ").append(toIndentedString(cohortId)).append("\n");
    sb.append("    surveyId: ").append(toIndentedString(surveyId)).append("\n");
    sb.append("    evaluations: ").append(toIndentedString(evaluations)).append("\n");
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

