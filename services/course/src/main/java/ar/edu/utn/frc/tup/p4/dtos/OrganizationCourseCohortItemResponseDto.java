package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CalibrationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.LocalDate;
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
 * Cohort of an organization as read by a service. It carries no students, staff or invitation codes. 
 */

@Schema(name = "OrganizationCourseCohortItemResponse", description = "Cohort of an organization as read by a service. It carries no students, staff or invitation codes. ")
@JsonTypeName("OrganizationCourseCohortItemResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class OrganizationCourseCohortItemResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("organization_id")
  private UUID organizationId;

  @JsonProperty("course_base_name")
  private String courseBaseName;

  @JsonProperty("status")
  private CohortStatusDto status;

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
  private Boolean authoringEnabled;

  @JsonProperty("calibration_status")
  private CalibrationStatusDto calibrationStatus;

  public OrganizationCourseCohortItemResponseDto id(UUID id) {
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

  public OrganizationCourseCohortItemResponseDto organizationId(UUID organizationId) {
    this.organizationId = organizationId;
    return this;
  }

  /**
   * Get organizationId
   * @return organizationId
  */
  @Valid 
  @Schema(name = "organization_id", required = false)
  public UUID getOrganizationId() {
    return organizationId;
  }

  public void setOrganizationId(UUID organizationId) {
    this.organizationId = organizationId;
  }

  public OrganizationCourseCohortItemResponseDto courseBaseName(String courseBaseName) {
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

  public OrganizationCourseCohortItemResponseDto status(CohortStatusDto status) {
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

  public OrganizationCourseCohortItemResponseDto startDate(LocalDate startDate) {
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

  public OrganizationCourseCohortItemResponseDto endDate(LocalDate endDate) {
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

  public OrganizationCourseCohortItemResponseDto settings(Object settings) {
    this.settings = settings;
    return this;
  }

  /**
   * Configurable data of the cohort, the same object GET /course-cohorts/{id} returns (display_name, modality, visibility, enrollment dates, max_students, git_organization, ...). 
   * @return settings
  */
  
  @Schema(name = "settings", description = "Configurable data of the cohort, the same object GET /course-cohorts/{id} returns (display_name, modality, visibility, enrollment dates, max_students, git_organization, ...). ", required = false)
  public Object getSettings() {
    return settings;
  }

  public void setSettings(Object settings) {
    this.settings = settings;
  }

  public OrganizationCourseCohortItemResponseDto aiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
    return this;
  }

  /**
   * Get aiEnabled
   * @return aiEnabled
  */
  
  @Schema(name = "ai_enabled", required = false)
  public Boolean getAiEnabled() {
    return aiEnabled;
  }

  public void setAiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
  }

  public OrganizationCourseCohortItemResponseDto authoringEnabled(Boolean authoringEnabled) {
    this.authoringEnabled = authoringEnabled;
    return this;
  }

  /**
   * Get authoringEnabled
   * @return authoringEnabled
  */
  
  @Schema(name = "authoring_enabled", required = false)
  public Boolean getAuthoringEnabled() {
    return authoringEnabled;
  }

  public void setAuthoringEnabled(Boolean authoringEnabled) {
    this.authoringEnabled = authoringEnabled;
  }

  public OrganizationCourseCohortItemResponseDto calibrationStatus(CalibrationStatusDto calibrationStatus) {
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

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    OrganizationCourseCohortItemResponseDto organizationCourseCohortItemResponse = (OrganizationCourseCohortItemResponseDto) o;
    return Objects.equals(this.id, organizationCourseCohortItemResponse.id) &&
        Objects.equals(this.organizationId, organizationCourseCohortItemResponse.organizationId) &&
        Objects.equals(this.courseBaseName, organizationCourseCohortItemResponse.courseBaseName) &&
        Objects.equals(this.status, organizationCourseCohortItemResponse.status) &&
        Objects.equals(this.startDate, organizationCourseCohortItemResponse.startDate) &&
        Objects.equals(this.endDate, organizationCourseCohortItemResponse.endDate) &&
        Objects.equals(this.settings, organizationCourseCohortItemResponse.settings) &&
        Objects.equals(this.aiEnabled, organizationCourseCohortItemResponse.aiEnabled) &&
        Objects.equals(this.authoringEnabled, organizationCourseCohortItemResponse.authoringEnabled) &&
        Objects.equals(this.calibrationStatus, organizationCourseCohortItemResponse.calibrationStatus);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, organizationId, courseBaseName, status, startDate, endDate, settings, aiEnabled, authoringEnabled, calibrationStatus);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class OrganizationCourseCohortItemResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    organizationId: ").append(toIndentedString(organizationId)).append("\n");
    sb.append("    courseBaseName: ").append(toIndentedString(courseBaseName)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    startDate: ").append(toIndentedString(startDate)).append("\n");
    sb.append("    endDate: ").append(toIndentedString(endDate)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
    sb.append("    aiEnabled: ").append(toIndentedString(aiEnabled)).append("\n");
    sb.append("    authoringEnabled: ").append(toIndentedString(authoringEnabled)).append("\n");
    sb.append("    calibrationStatus: ").append(toIndentedString(calibrationStatus)).append("\n");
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

