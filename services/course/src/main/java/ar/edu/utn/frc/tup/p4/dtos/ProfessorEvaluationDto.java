package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.QuestionDistributionDto;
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
 * ProfessorEvaluationDto
 */

@JsonTypeName("ProfessorEvaluation")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ProfessorEvaluationDto {

  @JsonProperty("professor_id")
  private UUID professorId;

  @JsonProperty("role")
  private String role;

  @JsonProperty("institutional_email")
  private String institutionalEmail;

  @JsonProperty("full_name")
  private String fullName;

  @JsonProperty("total_evaluations")
  private Long totalEvaluations;

  @JsonProperty("favorable_rating_percentage")
  private Double favorableRatingPercentage;

  @JsonProperty("questions")
  @Valid
  private List<QuestionDistributionDto> questions = null;

  public ProfessorEvaluationDto professorId(UUID professorId) {
    this.professorId = professorId;
    return this;
  }

  /**
   * Get professorId
   * @return professorId
  */
  @Valid 
  @Schema(name = "professor_id", required = false)
  public UUID getProfessorId() {
    return professorId;
  }

  public void setProfessorId(UUID professorId) {
    this.professorId = professorId;
  }

  public ProfessorEvaluationDto role(String role) {
    this.role = role;
    return this;
  }

  /**
   * Get role
   * @return role
  */
  
  @Schema(name = "role", required = false)
  public String getRole() {
    return role;
  }

  public void setRole(String role) {
    this.role = role;
  }

  public ProfessorEvaluationDto institutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
    return this;
  }

  /**
   * Get institutionalEmail
   * @return institutionalEmail
  */
  
  @Schema(name = "institutional_email", required = false)
  public String getInstitutionalEmail() {
    return institutionalEmail;
  }

  public void setInstitutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
  }

  public ProfessorEvaluationDto fullName(String fullName) {
    this.fullName = fullName;
    return this;
  }

  /**
   * Get fullName
   * @return fullName
  */
  
  @Schema(name = "full_name", required = false)
  public String getFullName() {
    return fullName;
  }

  public void setFullName(String fullName) {
    this.fullName = fullName;
  }

  public ProfessorEvaluationDto totalEvaluations(Long totalEvaluations) {
    this.totalEvaluations = totalEvaluations;
    return this;
  }

  /**
   * Get totalEvaluations
   * @return totalEvaluations
  */
  
  @Schema(name = "total_evaluations", required = false)
  public Long getTotalEvaluations() {
    return totalEvaluations;
  }

  public void setTotalEvaluations(Long totalEvaluations) {
    this.totalEvaluations = totalEvaluations;
  }

  public ProfessorEvaluationDto favorableRatingPercentage(Double favorableRatingPercentage) {
    this.favorableRatingPercentage = favorableRatingPercentage;
    return this;
  }

  /**
   * Get favorableRatingPercentage
   * @return favorableRatingPercentage
  */
  
  @Schema(name = "favorable_rating_percentage", required = false)
  public Double getFavorableRatingPercentage() {
    return favorableRatingPercentage;
  }

  public void setFavorableRatingPercentage(Double favorableRatingPercentage) {
    this.favorableRatingPercentage = favorableRatingPercentage;
  }

  public ProfessorEvaluationDto questions(List<QuestionDistributionDto> questions) {
    this.questions = questions;
    return this;
  }

  public ProfessorEvaluationDto addQuestionsItem(QuestionDistributionDto questionsItem) {
    if (this.questions == null) {
      this.questions = new ArrayList<>();
    }
    this.questions.add(questionsItem);
    return this;
  }

  /**
   * Get questions
   * @return questions
  */
  @Valid 
  @Schema(name = "questions", required = false)
  public List<QuestionDistributionDto> getQuestions() {
    return questions;
  }

  public void setQuestions(List<QuestionDistributionDto> questions) {
    this.questions = questions;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ProfessorEvaluationDto professorEvaluation = (ProfessorEvaluationDto) o;
    return Objects.equals(this.professorId, professorEvaluation.professorId) &&
        Objects.equals(this.role, professorEvaluation.role) &&
        Objects.equals(this.institutionalEmail, professorEvaluation.institutionalEmail) &&
        Objects.equals(this.fullName, professorEvaluation.fullName) &&
        Objects.equals(this.totalEvaluations, professorEvaluation.totalEvaluations) &&
        Objects.equals(this.favorableRatingPercentage, professorEvaluation.favorableRatingPercentage) &&
        Objects.equals(this.questions, professorEvaluation.questions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(professorId, role, institutionalEmail, fullName, totalEvaluations, favorableRatingPercentage, questions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ProfessorEvaluationDto {\n");
    sb.append("    professorId: ").append(toIndentedString(professorId)).append("\n");
    sb.append("    role: ").append(toIndentedString(role)).append("\n");
    sb.append("    institutionalEmail: ").append(toIndentedString(institutionalEmail)).append("\n");
    sb.append("    fullName: ").append(toIndentedString(fullName)).append("\n");
    sb.append("    totalEvaluations: ").append(toIndentedString(totalEvaluations)).append("\n");
    sb.append("    favorableRatingPercentage: ").append(toIndentedString(favorableRatingPercentage)).append("\n");
    sb.append("    questions: ").append(toIndentedString(questions)).append("\n");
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

