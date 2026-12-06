package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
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
 * CourseCohortItemResponseDto
 */

@JsonTypeName("CourseCohortItemResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseCohortItemResponseDto {

  @JsonProperty("id")
  private UUID id;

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

  @JsonProperty("professor_role")
  private CohortProfessorRoleDto professorRole;

  @JsonProperty("invitation_code")
  private String invitationCode;

  @JsonProperty("settings")
  private Object settings;

  public CourseCohortItemResponseDto id(UUID id) {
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

  public CourseCohortItemResponseDto courseBaseName(String courseBaseName) {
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

  public CourseCohortItemResponseDto status(CohortStatusDto status) {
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

  public CourseCohortItemResponseDto startDate(LocalDate startDate) {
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

  public CourseCohortItemResponseDto endDate(LocalDate endDate) {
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

  public CourseCohortItemResponseDto professorRole(CohortProfessorRoleDto professorRole) {
    this.professorRole = professorRole;
    return this;
  }

  /**
   * Get professorRole
   * @return professorRole
  */
  @Valid 
  @Schema(name = "professor_role", required = false)
  public CohortProfessorRoleDto getProfessorRole() {
    return professorRole;
  }

  public void setProfessorRole(CohortProfessorRoleDto professorRole) {
    this.professorRole = professorRole;
  }

  public CourseCohortItemResponseDto invitationCode(String invitationCode) {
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

  public CourseCohortItemResponseDto settings(Object settings) {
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

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseCohortItemResponseDto courseCohortItemResponse = (CourseCohortItemResponseDto) o;
    return Objects.equals(this.id, courseCohortItemResponse.id) &&
        Objects.equals(this.courseBaseName, courseCohortItemResponse.courseBaseName) &&
        Objects.equals(this.status, courseCohortItemResponse.status) &&
        Objects.equals(this.startDate, courseCohortItemResponse.startDate) &&
        Objects.equals(this.endDate, courseCohortItemResponse.endDate) &&
        Objects.equals(this.professorRole, courseCohortItemResponse.professorRole) &&
        Objects.equals(this.invitationCode, courseCohortItemResponse.invitationCode) &&
        Objects.equals(this.settings, courseCohortItemResponse.settings);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseBaseName, status, startDate, endDate, professorRole, invitationCode, settings);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseCohortItemResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseBaseName: ").append(toIndentedString(courseBaseName)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    startDate: ").append(toIndentedString(startDate)).append("\n");
    sb.append("    endDate: ").append(toIndentedString(endDate)).append("\n");
    sb.append("    professorRole: ").append(toIndentedString(professorRole)).append("\n");
    sb.append("    invitationCode: ").append(toIndentedString(invitationCode)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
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

