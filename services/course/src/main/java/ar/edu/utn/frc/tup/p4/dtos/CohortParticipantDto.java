package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortGroupDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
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
 * CohortParticipantDto
 */

@JsonTypeName("CohortParticipant")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortParticipantDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("user_id")
  private UUID userId;

  @JsonProperty("first_name")
  private String firstName;

  @JsonProperty("last_name")
  private String lastName;

  @JsonProperty("full_name")
  private String fullName;

  @JsonProperty("email")
  private String email;

  @JsonProperty("student_number")
  private String studentNumber;

  @JsonProperty("role")
  private CohortParticipantRoleDto role;

  @JsonProperty("status")
  private String status;

  @JsonProperty("group_id")
  private UUID groupId;

  @JsonProperty("group_name")
  private String groupName;

  @JsonProperty("groups")
  @Valid
  private List<CohortGroupDto> groups = null;

  @JsonProperty("last_connection_datetime")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime lastConnectionDatetime;

  @JsonProperty("enrolled_datetime")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime enrolledDatetime;

  @JsonProperty("request_sent_datetime")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime requestSentDatetime;

  public CohortParticipantDto id(UUID id) {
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

  public CohortParticipantDto userId(UUID userId) {
    this.userId = userId;
    return this;
  }

  /**
   * Get userId
   * @return userId
  */
  @Valid 
  @Schema(name = "user_id", required = false)
  public UUID getUserId() {
    return userId;
  }

  public void setUserId(UUID userId) {
    this.userId = userId;
  }

  public CohortParticipantDto firstName(String firstName) {
    this.firstName = firstName;
    return this;
  }

  /**
   * Get firstName
   * @return firstName
  */
  
  @Schema(name = "first_name", required = false)
  public String getFirstName() {
    return firstName;
  }

  public void setFirstName(String firstName) {
    this.firstName = firstName;
  }

  public CohortParticipantDto lastName(String lastName) {
    this.lastName = lastName;
    return this;
  }

  /**
   * Get lastName
   * @return lastName
  */
  
  @Schema(name = "last_name", required = false)
  public String getLastName() {
    return lastName;
  }

  public void setLastName(String lastName) {
    this.lastName = lastName;
  }

  public CohortParticipantDto fullName(String fullName) {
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

  public CohortParticipantDto email(String email) {
    this.email = email;
    return this;
  }

  /**
   * Get email
   * @return email
  */
  
  @Schema(name = "email", required = false)
  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public CohortParticipantDto studentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
    return this;
  }

  /**
   * Student number (legajo) of the enrollment; null when it has none or for staff.
   * @return studentNumber
  */
  
  @Schema(name = "student_number", description = "Student number (legajo) of the enrollment; null when it has none or for staff.", required = false)
  public String getStudentNumber() {
    return studentNumber;
  }

  public void setStudentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
  }

  public CohortParticipantDto role(CohortParticipantRoleDto role) {
    this.role = role;
    return this;
  }

  /**
   * Get role
   * @return role
  */
  @Valid 
  @Schema(name = "role", required = false)
  public CohortParticipantRoleDto getRole() {
    return role;
  }

  public void setRole(CohortParticipantRoleDto role) {
    this.role = role;
  }

  public CohortParticipantDto status(String status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  
  @Schema(name = "status", required = false)
  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public CohortParticipantDto groupId(UUID groupId) {
    this.groupId = groupId;
    return this;
  }

  /**
   * Legacy single-group field. Use groups instead.
   * @return groupId
  */
  @Valid 
  @Schema(name = "group_id", description = "Legacy single-group field. Use groups instead.", required = false)
  public UUID getGroupId() {
    return groupId;
  }

  public void setGroupId(UUID groupId) {
    this.groupId = groupId;
  }

  public CohortParticipantDto groupName(String groupName) {
    this.groupName = groupName;
    return this;
  }

  /**
   * Legacy single-group field. Use groups instead.
   * @return groupName
  */
  
  @Schema(name = "group_name", description = "Legacy single-group field. Use groups instead.", required = false)
  public String getGroupName() {
    return groupName;
  }

  public void setGroupName(String groupName) {
    this.groupName = groupName;
  }

  public CohortParticipantDto groups(List<CohortGroupDto> groups) {
    this.groups = groups;
    return this;
  }

  public CohortParticipantDto addGroupsItem(CohortGroupDto groupsItem) {
    if (this.groups == null) {
      this.groups = new ArrayList<>();
    }
    this.groups.add(groupsItem);
    return this;
  }

  /**
   * Get groups
   * @return groups
  */
  @Valid 
  @Schema(name = "groups", required = false)
  public List<CohortGroupDto> getGroups() {
    return groups;
  }

  public void setGroups(List<CohortGroupDto> groups) {
    this.groups = groups;
  }

  public CohortParticipantDto lastConnectionDatetime(OffsetDateTime lastConnectionDatetime) {
    this.lastConnectionDatetime = lastConnectionDatetime;
    return this;
  }

  /**
   * Get lastConnectionDatetime
   * @return lastConnectionDatetime
  */
  @Valid 
  @Schema(name = "last_connection_datetime", required = false)
  public OffsetDateTime getLastConnectionDatetime() {
    return lastConnectionDatetime;
  }

  public void setLastConnectionDatetime(OffsetDateTime lastConnectionDatetime) {
    this.lastConnectionDatetime = lastConnectionDatetime;
  }

  public CohortParticipantDto enrolledDatetime(OffsetDateTime enrolledDatetime) {
    this.enrolledDatetime = enrolledDatetime;
    return this;
  }

  /**
   * Get enrolledDatetime
   * @return enrolledDatetime
  */
  @Valid 
  @Schema(name = "enrolled_datetime", required = false)
  public OffsetDateTime getEnrolledDatetime() {
    return enrolledDatetime;
  }

  public void setEnrolledDatetime(OffsetDateTime enrolledDatetime) {
    this.enrolledDatetime = enrolledDatetime;
  }

  public CohortParticipantDto requestSentDatetime(OffsetDateTime requestSentDatetime) {
    this.requestSentDatetime = requestSentDatetime;
    return this;
  }

  /**
   * Get requestSentDatetime
   * @return requestSentDatetime
  */
  @Valid 
  @Schema(name = "request_sent_datetime", required = false)
  public OffsetDateTime getRequestSentDatetime() {
    return requestSentDatetime;
  }

  public void setRequestSentDatetime(OffsetDateTime requestSentDatetime) {
    this.requestSentDatetime = requestSentDatetime;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortParticipantDto cohortParticipant = (CohortParticipantDto) o;
    return Objects.equals(this.id, cohortParticipant.id) &&
        Objects.equals(this.userId, cohortParticipant.userId) &&
        Objects.equals(this.firstName, cohortParticipant.firstName) &&
        Objects.equals(this.lastName, cohortParticipant.lastName) &&
        Objects.equals(this.fullName, cohortParticipant.fullName) &&
        Objects.equals(this.email, cohortParticipant.email) &&
        Objects.equals(this.studentNumber, cohortParticipant.studentNumber) &&
        Objects.equals(this.role, cohortParticipant.role) &&
        Objects.equals(this.status, cohortParticipant.status) &&
        Objects.equals(this.groupId, cohortParticipant.groupId) &&
        Objects.equals(this.groupName, cohortParticipant.groupName) &&
        Objects.equals(this.groups, cohortParticipant.groups) &&
        Objects.equals(this.lastConnectionDatetime, cohortParticipant.lastConnectionDatetime) &&
        Objects.equals(this.enrolledDatetime, cohortParticipant.enrolledDatetime) &&
        Objects.equals(this.requestSentDatetime, cohortParticipant.requestSentDatetime);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, userId, firstName, lastName, fullName, email, studentNumber, role, status, groupId, groupName, groups, lastConnectionDatetime, enrolledDatetime, requestSentDatetime);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortParticipantDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    userId: ").append(toIndentedString(userId)).append("\n");
    sb.append("    firstName: ").append(toIndentedString(firstName)).append("\n");
    sb.append("    lastName: ").append(toIndentedString(lastName)).append("\n");
    sb.append("    fullName: ").append(toIndentedString(fullName)).append("\n");
    sb.append("    email: ").append(toIndentedString(email)).append("\n");
    sb.append("    studentNumber: ").append(toIndentedString(studentNumber)).append("\n");
    sb.append("    role: ").append(toIndentedString(role)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    groupId: ").append(toIndentedString(groupId)).append("\n");
    sb.append("    groupName: ").append(toIndentedString(groupName)).append("\n");
    sb.append("    groups: ").append(toIndentedString(groups)).append("\n");
    sb.append("    lastConnectionDatetime: ").append(toIndentedString(lastConnectionDatetime)).append("\n");
    sb.append("    enrolledDatetime: ").append(toIndentedString(enrolledDatetime)).append("\n");
    sb.append("    requestSentDatetime: ").append(toIndentedString(requestSentDatetime)).append("\n");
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

