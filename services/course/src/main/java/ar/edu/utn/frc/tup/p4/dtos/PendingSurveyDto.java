package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * PendingSurveyDto
 */

@JsonTypeName("PendingSurvey")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class PendingSurveyDto {

  @JsonProperty("survey_id")
  private UUID surveyId;

  @JsonProperty("cohort_id")
  private UUID cohortId;

  @JsonProperty("subject_name")
  private String subjectName;

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("archived_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime archivedAt;

  public PendingSurveyDto surveyId(UUID surveyId) {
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

  public PendingSurveyDto cohortId(UUID cohortId) {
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

  public PendingSurveyDto subjectName(String subjectName) {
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

  public PendingSurveyDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Get title
   * @return title
  */
  
  @Schema(name = "title", required = false)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public PendingSurveyDto description(String description) {
    this.description = description;
    return this;
  }

  /**
   * Get description
   * @return description
  */
  
  @Schema(name = "description", required = false)
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public PendingSurveyDto archivedAt(OffsetDateTime archivedAt) {
    this.archivedAt = archivedAt;
    return this;
  }

  /**
   * Get archivedAt
   * @return archivedAt
  */
  @Valid 
  @Schema(name = "archived_at", required = false)
  public OffsetDateTime getArchivedAt() {
    return archivedAt;
  }

  public void setArchivedAt(OffsetDateTime archivedAt) {
    this.archivedAt = archivedAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    PendingSurveyDto pendingSurvey = (PendingSurveyDto) o;
    return Objects.equals(this.surveyId, pendingSurvey.surveyId) &&
        Objects.equals(this.cohortId, pendingSurvey.cohortId) &&
        Objects.equals(this.subjectName, pendingSurvey.subjectName) &&
        Objects.equals(this.title, pendingSurvey.title) &&
        Objects.equals(this.description, pendingSurvey.description) &&
        Objects.equals(this.archivedAt, pendingSurvey.archivedAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(surveyId, cohortId, subjectName, title, description, archivedAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class PendingSurveyDto {\n");
    sb.append("    surveyId: ").append(toIndentedString(surveyId)).append("\n");
    sb.append("    cohortId: ").append(toIndentedString(cohortId)).append("\n");
    sb.append("    subjectName: ").append(toIndentedString(subjectName)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    archivedAt: ").append(toIndentedString(archivedAt)).append("\n");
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

