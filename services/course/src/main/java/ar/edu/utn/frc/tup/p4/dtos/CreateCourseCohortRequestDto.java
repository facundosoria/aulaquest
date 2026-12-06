package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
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
 * CreateCourseCohortRequestDto
 */

@JsonTypeName("CreateCourseCohortRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateCourseCohortRequestDto {

  @JsonProperty("course_base_id")
  private UUID courseBaseId;

  @JsonProperty("professor_id")
  private UUID professorId;

  @JsonProperty("start_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate startDate;

  @JsonProperty("end_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate endDate;

  @JsonProperty("settings")
  private Object settings;

  @JsonProperty("professor_ids")
  @Valid
  private List<UUID> professorIds = null;

  @JsonProperty("professors")
  @Valid
  private List<CohortProfessorAssignmentDto> professors = null;

  @JsonProperty("organization")
  private String organization;

  @JsonProperty("git_organization")
  private String gitOrganization;

  @JsonProperty("ai_enabled")
  private Boolean aiEnabled;

  public CreateCourseCohortRequestDto courseBaseId(UUID courseBaseId) {
    this.courseBaseId = courseBaseId;
    return this;
  }

  /**
   * Get courseBaseId
   * @return courseBaseId
  */
  @NotNull @Valid 
  @Schema(name = "course_base_id", required = true)
  public UUID getCourseBaseId() {
    return courseBaseId;
  }

  public void setCourseBaseId(UUID courseBaseId) {
    this.courseBaseId = courseBaseId;
  }

  public CreateCourseCohortRequestDto professorId(UUID professorId) {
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

  public CreateCourseCohortRequestDto startDate(LocalDate startDate) {
    this.startDate = startDate;
    return this;
  }

  /**
   * Get startDate
   * @return startDate
  */
  @NotNull @Valid 
  @Schema(name = "start_date", required = true)
  public LocalDate getStartDate() {
    return startDate;
  }

  public void setStartDate(LocalDate startDate) {
    this.startDate = startDate;
  }

  public CreateCourseCohortRequestDto endDate(LocalDate endDate) {
    this.endDate = endDate;
    return this;
  }

  /**
   * Get endDate
   * @return endDate
  */
  @NotNull @Valid 
  @Schema(name = "end_date", required = true)
  public LocalDate getEndDate() {
    return endDate;
  }

  public void setEndDate(LocalDate endDate) {
    this.endDate = endDate;
  }

  public CreateCourseCohortRequestDto settings(Object settings) {
    this.settings = settings;
    return this;
  }

  /**
   * Get settings
   * @return settings
  */
  
  @Schema(name = "settings", required = false)
  public Object getSettings() {
    return settings;
  }

  public void setSettings(Object settings) {
    this.settings = settings;
  }

  public CreateCourseCohortRequestDto professorIds(List<UUID> professorIds) {
    this.professorIds = professorIds;
    return this;
  }

  public CreateCourseCohortRequestDto addProfessorIdsItem(UUID professorIdsItem) {
    if (this.professorIds == null) {
      this.professorIds = new ArrayList<>();
    }
    this.professorIds.add(professorIdsItem);
    return this;
  }

  /**
   * Get professorIds
   * @return professorIds
  */
  @Valid 
  @Schema(name = "professor_ids", required = false)
  public List<UUID> getProfessorIds() {
    return professorIds;
  }

  public void setProfessorIds(List<UUID> professorIds) {
    this.professorIds = professorIds;
  }

  public CreateCourseCohortRequestDto professors(List<CohortProfessorAssignmentDto> professors) {
    this.professors = professors;
    return this;
  }

  public CreateCourseCohortRequestDto addProfessorsItem(CohortProfessorAssignmentDto professorsItem) {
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
  public List<CohortProfessorAssignmentDto> getProfessors() {
    return professors;
  }

  public void setProfessors(List<CohortProfessorAssignmentDto> professors) {
    this.professors = professors;
  }

  public CreateCourseCohortRequestDto organization(String organization) {
    this.organization = organization;
    return this;
  }

  /**
   * Optional Git organization associated with the cohort (e.g. GitHub organization)
   * @return organization
  */
  
  @Schema(name = "organization", description = "Optional Git organization associated with the cohort (e.g. GitHub organization)", required = false)
  public String getOrganization() {
    return organization;
  }

  public void setOrganization(String organization) {
    this.organization = organization;
  }

  public CreateCourseCohortRequestDto gitOrganization(String gitOrganization) {
    this.gitOrganization = gitOrganization;
    return this;
  }

  /**
   * Optional alias for Git organization associated with the cohort
   * @return gitOrganization
  */
  
  @Schema(name = "git_organization", description = "Optional alias for Git organization associated with the cohort", required = false)
  public String getGitOrganization() {
    return gitOrganization;
  }

  public void setGitOrganization(String gitOrganization) {
    this.gitOrganization = gitOrganization;
  }

  public CreateCourseCohortRequestDto aiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
    return this;
  }

  /**
   * Whether the cohort uses AI features. Defaults to false; true records a pending calibration request and AI stays disabled until the current calibration is approved. 
   * @return aiEnabled
  */
  
  @Schema(name = "ai_enabled", description = "Whether the cohort uses AI features. Defaults to false; true records a pending calibration request and AI stays disabled until the current calibration is approved. ", required = false)
  public Boolean getAiEnabled() {
    return aiEnabled;
  }

  public void setAiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateCourseCohortRequestDto createCourseCohortRequest = (CreateCourseCohortRequestDto) o;
    return Objects.equals(this.courseBaseId, createCourseCohortRequest.courseBaseId) &&
        Objects.equals(this.professorId, createCourseCohortRequest.professorId) &&
        Objects.equals(this.startDate, createCourseCohortRequest.startDate) &&
        Objects.equals(this.endDate, createCourseCohortRequest.endDate) &&
        Objects.equals(this.settings, createCourseCohortRequest.settings) &&
        Objects.equals(this.professorIds, createCourseCohortRequest.professorIds) &&
        Objects.equals(this.professors, createCourseCohortRequest.professors) &&
        Objects.equals(this.organization, createCourseCohortRequest.organization) &&
        Objects.equals(this.gitOrganization, createCourseCohortRequest.gitOrganization) &&
        Objects.equals(this.aiEnabled, createCourseCohortRequest.aiEnabled);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseBaseId, professorId, startDate, endDate, settings, professorIds, professors, organization, gitOrganization, aiEnabled);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateCourseCohortRequestDto {\n");
    sb.append("    courseBaseId: ").append(toIndentedString(courseBaseId)).append("\n");
    sb.append("    professorId: ").append(toIndentedString(professorId)).append("\n");
    sb.append("    startDate: ").append(toIndentedString(startDate)).append("\n");
    sb.append("    endDate: ").append(toIndentedString(endDate)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
    sb.append("    professorIds: ").append(toIndentedString(professorIds)).append("\n");
    sb.append("    professors: ").append(toIndentedString(professors)).append("\n");
    sb.append("    organization: ").append(toIndentedString(organization)).append("\n");
    sb.append("    gitOrganization: ").append(toIndentedString(gitOrganization)).append("\n");
    sb.append("    aiEnabled: ").append(toIndentedString(aiEnabled)).append("\n");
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

