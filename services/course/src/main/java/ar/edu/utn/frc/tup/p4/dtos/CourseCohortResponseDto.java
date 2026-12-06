package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CalibrationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.LocalDate;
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
 * CourseCohortResponseDto
 */

@JsonTypeName("CourseCohortResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseCohortResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_base_id")
  private UUID courseBaseId;

  @JsonProperty("course_base_name")
  private String courseBaseName;

  @JsonProperty("professor_id")
  private UUID professorId;

  @JsonProperty("status")
  private CohortStatusDto status;

  @JsonProperty("invitation_code")
  private String invitationCode;

  @JsonProperty("is_active")
  private Boolean isActive = true;

  @JsonProperty("course_cohort_origin_id")
  private UUID courseCohortOriginId;

  @JsonProperty("start_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate startDate;

  @JsonProperty("end_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate endDate;

  @JsonProperty("settings")
  private Object settings;

  @JsonProperty("ai_enabled")
  private Boolean aiEnabled;

  @JsonProperty("authoring_enabled")
  private Boolean authoringEnabled = false;

  @JsonProperty("calibration_status")
  private CalibrationStatusDto calibrationStatus;

  @JsonProperty("ai_requested_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime aiRequestedAt;

  @JsonProperty("calibration_checked_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime calibrationCheckedAt;

  @JsonProperty("calibration_activation_id")
  private UUID calibrationActivationId;

  @JsonProperty("next_step")
  private String nextStep;

  @JsonProperty("created_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime createdAt;

  public CourseCohortResponseDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @Valid 
  @Schema(name = "id", required = false)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public CourseCohortResponseDto courseBaseId(UUID courseBaseId) {
    this.courseBaseId = courseBaseId;
    return this;
  }

  /**
   * Get courseBaseId
   * @return courseBaseId
  */
  @Valid 
  @Schema(name = "course_base_id", required = false)
  public UUID getCourseBaseId() {
    return courseBaseId;
  }

  public void setCourseBaseId(UUID courseBaseId) {
    this.courseBaseId = courseBaseId;
  }

  public CourseCohortResponseDto courseBaseName(String courseBaseName) {
    this.courseBaseName = courseBaseName;
    return this;
  }

  /**
   * Get courseBaseName
   * @return courseBaseName
  */
  
  @Schema(name = "course_base_name", required = false)
  public String getCourseBaseName() {
    return courseBaseName;
  }

  public void setCourseBaseName(String courseBaseName) {
    this.courseBaseName = courseBaseName;
  }

  public CourseCohortResponseDto professorId(UUID professorId) {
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

  public CourseCohortResponseDto status(CohortStatusDto status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @Valid 
  @Schema(name = "status", required = false)
  public CohortStatusDto getStatus() {
    return status;
  }

  public void setStatus(CohortStatusDto status) {
    this.status = status;
  }

  public CourseCohortResponseDto invitationCode(String invitationCode) {
    this.invitationCode = invitationCode;
    return this;
  }

  /**
   * Get invitationCode
   * @return invitationCode
  */
  
  @Schema(name = "invitation_code", required = false)
  public String getInvitationCode() {
    return invitationCode;
  }

  public void setInvitationCode(String invitationCode) {
    this.invitationCode = invitationCode;
  }

  public CourseCohortResponseDto isActive(Boolean isActive) {
    this.isActive = isActive;
    return this;
  }

  /**
   * Get isActive
   * @return isActive
  */
  
  @Schema(name = "is_active", required = false)
  public Boolean getIsActive() {
    return isActive;
  }

  public void setIsActive(Boolean isActive) {
    this.isActive = isActive;
  }

  public CourseCohortResponseDto courseCohortOriginId(UUID courseCohortOriginId) {
    this.courseCohortOriginId = courseCohortOriginId;
    return this;
  }

  /**
   * Get courseCohortOriginId
   * @return courseCohortOriginId
  */
  @Valid 
  @Schema(name = "course_cohort_origin_id", required = false)
  public UUID getCourseCohortOriginId() {
    return courseCohortOriginId;
  }

  public void setCourseCohortOriginId(UUID courseCohortOriginId) {
    this.courseCohortOriginId = courseCohortOriginId;
  }

  public CourseCohortResponseDto startDate(LocalDate startDate) {
    this.startDate = startDate;
    return this;
  }

  /**
   * Get startDate
   * @return startDate
  */
  @Valid 
  @Schema(name = "start_date", required = false)
  public LocalDate getStartDate() {
    return startDate;
  }

  public void setStartDate(LocalDate startDate) {
    this.startDate = startDate;
  }

  public CourseCohortResponseDto endDate(LocalDate endDate) {
    this.endDate = endDate;
    return this;
  }

  /**
   * Get endDate
   * @return endDate
  */
  @Valid 
  @Schema(name = "end_date", required = false)
  public LocalDate getEndDate() {
    return endDate;
  }

  public void setEndDate(LocalDate endDate) {
    this.endDate = endDate;
  }

  public CourseCohortResponseDto settings(Object settings) {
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

  public CourseCohortResponseDto aiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
    return this;
  }

  /**
   * Whether the cohort uses AI features
   * @return aiEnabled
  */
  
  @Schema(name = "ai_enabled", description = "Whether the cohort uses AI features", required = false)
  public Boolean getAiEnabled() {
    return aiEnabled;
  }

  public void setAiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
  }

  public CourseCohortResponseDto authoringEnabled(Boolean authoringEnabled) {
    this.authoringEnabled = authoringEnabled;
    return this;
  }

  /**
   * Persisted per-cohort authoring preference. It is independent from ai_enabled and defaults to false; practical authoring is effective only when both ai_enabled and authoring_enabled are true. New and cloned cohorts start false. 
   * @return authoringEnabled
  */
  @NotNull 
  @Schema(name = "authoring_enabled", description = "Persisted per-cohort authoring preference. It is independent from ai_enabled and defaults to false; practical authoring is effective only when both ai_enabled and authoring_enabled are true. New and cloned cohorts start false. ", required = true)
  public Boolean getAuthoringEnabled() {
    return authoringEnabled;
  }

  public void setAuthoringEnabled(Boolean authoringEnabled) {
    this.authoringEnabled = authoringEnabled;
  }

  public CourseCohortResponseDto calibrationStatus(CalibrationStatusDto calibrationStatus) {
    this.calibrationStatus = calibrationStatus;
    return this;
  }

  /**
   * Get calibrationStatus
   * @return calibrationStatus
  */
  @Valid 
  @Schema(name = "calibration_status", required = false)
  public CalibrationStatusDto getCalibrationStatus() {
    return calibrationStatus;
  }

  public void setCalibrationStatus(CalibrationStatusDto calibrationStatus) {
    this.calibrationStatus = calibrationStatus;
  }

  public CourseCohortResponseDto aiRequestedAt(OffsetDateTime aiRequestedAt) {
    this.aiRequestedAt = aiRequestedAt;
    return this;
  }

  /**
   * Moment the teacher asked for AI while there was no active calibration
   * @return aiRequestedAt
  */
  @Valid 
  @Schema(name = "ai_requested_at", description = "Moment the teacher asked for AI while there was no active calibration", required = false)
  public OffsetDateTime getAiRequestedAt() {
    return aiRequestedAt;
  }

  public void setAiRequestedAt(OffsetDateTime aiRequestedAt) {
    this.aiRequestedAt = aiRequestedAt;
  }

  public CourseCohortResponseDto calibrationCheckedAt(OffsetDateTime calibrationCheckedAt) {
    this.calibrationCheckedAt = calibrationCheckedAt;
    return this;
  }

  /**
   * Last time the active calibration was verified against the LLM service
   * @return calibrationCheckedAt
  */
  @Valid 
  @Schema(name = "calibration_checked_at", description = "Last time the active calibration was verified against the LLM service", required = false)
  public OffsetDateTime getCalibrationCheckedAt() {
    return calibrationCheckedAt;
  }

  public void setCalibrationCheckedAt(OffsetDateTime calibrationCheckedAt) {
    this.calibrationCheckedAt = calibrationCheckedAt;
  }

  public CourseCohortResponseDto calibrationActivationId(UUID calibrationActivationId) {
    this.calibrationActivationId = calibrationActivationId;
    return this;
  }

  /**
   * Activation in force, as reported by the last CALIBRATION_ACTIVATED event
   * @return calibrationActivationId
  */
  @Valid 
  @Schema(name = "calibration_activation_id", description = "Activation in force, as reported by the last CALIBRATION_ACTIVATED event", required = false)
  public UUID getCalibrationActivationId() {
    return calibrationActivationId;
  }

  public void setCalibrationActivationId(UUID calibrationActivationId) {
    this.calibrationActivationId = calibrationActivationId;
  }

  public CourseCohortResponseDto nextStep(String nextStep) {
    this.nextStep = nextStep;
    return this;
  }

  /**
   * Only present on a 202: the teacher must calibrate before AI can be enabled. Its value is calibrate. 
   * @return nextStep
  */
  
  @Schema(name = "next_step", description = "Only present on a 202: the teacher must calibrate before AI can be enabled. Its value is calibrate. ", required = false)
  public String getNextStep() {
    return nextStep;
  }

  public void setNextStep(String nextStep) {
    this.nextStep = nextStep;
  }

  public CourseCohortResponseDto createdAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
    return this;
  }

  /**
   * Get createdAt
   * @return createdAt
  */
  @Valid 
  @Schema(name = "created_at", required = false)
  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseCohortResponseDto courseCohortResponse = (CourseCohortResponseDto) o;
    return Objects.equals(this.id, courseCohortResponse.id) &&
        Objects.equals(this.courseBaseId, courseCohortResponse.courseBaseId) &&
        Objects.equals(this.courseBaseName, courseCohortResponse.courseBaseName) &&
        Objects.equals(this.professorId, courseCohortResponse.professorId) &&
        Objects.equals(this.status, courseCohortResponse.status) &&
        Objects.equals(this.invitationCode, courseCohortResponse.invitationCode) &&
        Objects.equals(this.isActive, courseCohortResponse.isActive) &&
        Objects.equals(this.courseCohortOriginId, courseCohortResponse.courseCohortOriginId) &&
        Objects.equals(this.startDate, courseCohortResponse.startDate) &&
        Objects.equals(this.endDate, courseCohortResponse.endDate) &&
        Objects.equals(this.settings, courseCohortResponse.settings) &&
        Objects.equals(this.aiEnabled, courseCohortResponse.aiEnabled) &&
        Objects.equals(this.authoringEnabled, courseCohortResponse.authoringEnabled) &&
        Objects.equals(this.calibrationStatus, courseCohortResponse.calibrationStatus) &&
        Objects.equals(this.aiRequestedAt, courseCohortResponse.aiRequestedAt) &&
        Objects.equals(this.calibrationCheckedAt, courseCohortResponse.calibrationCheckedAt) &&
        Objects.equals(this.calibrationActivationId, courseCohortResponse.calibrationActivationId) &&
        Objects.equals(this.nextStep, courseCohortResponse.nextStep) &&
        Objects.equals(this.createdAt, courseCohortResponse.createdAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseBaseId, courseBaseName, professorId, status, invitationCode, isActive, courseCohortOriginId, startDate, endDate, settings, aiEnabled, authoringEnabled, calibrationStatus, aiRequestedAt, calibrationCheckedAt, calibrationActivationId, nextStep, createdAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseCohortResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseBaseId: ").append(toIndentedString(courseBaseId)).append("\n");
    sb.append("    courseBaseName: ").append(toIndentedString(courseBaseName)).append("\n");
    sb.append("    professorId: ").append(toIndentedString(professorId)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    invitationCode: ").append(toIndentedString(invitationCode)).append("\n");
    sb.append("    isActive: ").append(toIndentedString(isActive)).append("\n");
    sb.append("    courseCohortOriginId: ").append(toIndentedString(courseCohortOriginId)).append("\n");
    sb.append("    startDate: ").append(toIndentedString(startDate)).append("\n");
    sb.append("    endDate: ").append(toIndentedString(endDate)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
    sb.append("    aiEnabled: ").append(toIndentedString(aiEnabled)).append("\n");
    sb.append("    authoringEnabled: ").append(toIndentedString(authoringEnabled)).append("\n");
    sb.append("    calibrationStatus: ").append(toIndentedString(calibrationStatus)).append("\n");
    sb.append("    aiRequestedAt: ").append(toIndentedString(aiRequestedAt)).append("\n");
    sb.append("    calibrationCheckedAt: ").append(toIndentedString(calibrationCheckedAt)).append("\n");
    sb.append("    calibrationActivationId: ").append(toIndentedString(calibrationActivationId)).append("\n");
    sb.append("    nextStep: ").append(toIndentedString(nextStep)).append("\n");
    sb.append("    createdAt: ").append(toIndentedString(createdAt)).append("\n");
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

