package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.FormSectionDto;
import ar.edu.utn.frc.tup.p4.dtos.ProfessorSummaryDto;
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
 * EvaluationFormResponseDto
 */

@JsonTypeName("EvaluationFormResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class EvaluationFormResponseDto {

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

  @JsonProperty("professors")
  @Valid
  private List<ProfessorSummaryDto> professors = null;

  @JsonProperty("sections")
  @Valid
  private List<FormSectionDto> sections = null;

  public EvaluationFormResponseDto surveyId(UUID surveyId) {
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

  public EvaluationFormResponseDto cohortId(UUID cohortId) {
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

  public EvaluationFormResponseDto subjectName(String subjectName) {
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

  public EvaluationFormResponseDto title(String title) {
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

  public EvaluationFormResponseDto description(String description) {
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

  public EvaluationFormResponseDto professors(List<ProfessorSummaryDto> professors) {
    this.professors = professors;
    return this;
  }

  public EvaluationFormResponseDto addProfessorsItem(ProfessorSummaryDto professorsItem) {
    if (this.professors == null) {
      this.professors = new ArrayList<>();
    }
    this.professors.add(professorsItem);
    return this;
  }

  /**
   * Get professors
   * @return professors
  */
  @Valid 
  @Schema(name = "professors", required = false)
  public List<ProfessorSummaryDto> getProfessors() {
    return professors;
  }

  public void setProfessors(List<ProfessorSummaryDto> professors) {
    this.professors = professors;
  }

  public EvaluationFormResponseDto sections(List<FormSectionDto> sections) {
    this.sections = sections;
    return this;
  }

  public EvaluationFormResponseDto addSectionsItem(FormSectionDto sectionsItem) {
    if (this.sections == null) {
      this.sections = new ArrayList<>();
    }
    this.sections.add(sectionsItem);
    return this;
  }

  /**
   * Get sections
   * @return sections
  */
  @Valid 
  @Schema(name = "sections", required = false)
  public List<FormSectionDto> getSections() {
    return sections;
  }

  public void setSections(List<FormSectionDto> sections) {
    this.sections = sections;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    EvaluationFormResponseDto evaluationFormResponse = (EvaluationFormResponseDto) o;
    return Objects.equals(this.surveyId, evaluationFormResponse.surveyId) &&
        Objects.equals(this.cohortId, evaluationFormResponse.cohortId) &&
        Objects.equals(this.subjectName, evaluationFormResponse.subjectName) &&
        Objects.equals(this.title, evaluationFormResponse.title) &&
        Objects.equals(this.description, evaluationFormResponse.description) &&
        Objects.equals(this.professors, evaluationFormResponse.professors) &&
        Objects.equals(this.sections, evaluationFormResponse.sections);
  }

  @Override
  public int hashCode() {
    return Objects.hash(surveyId, cohortId, subjectName, title, description, professors, sections);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class EvaluationFormResponseDto {\n");
    sb.append("    surveyId: ").append(toIndentedString(surveyId)).append("\n");
    sb.append("    cohortId: ").append(toIndentedString(cohortId)).append("\n");
    sb.append("    subjectName: ").append(toIndentedString(subjectName)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    professors: ").append(toIndentedString(professors)).append("\n");
    sb.append("    sections: ").append(toIndentedString(sections)).append("\n");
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

