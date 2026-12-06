package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * AttendanceRosterStudentDto
 */

@JsonTypeName("AttendanceRosterStudent")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceRosterStudentDto {

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("full_name")
  private String fullName;

  @JsonProperty("email")
  private String email;

  @JsonProperty("student_number")
  private String studentNumber;

  @JsonProperty("status_id")
  private UUID statusId;

  @JsonProperty("tag_ids")
  @Valid
  private List<UUID> tagIds = null;

  @JsonProperty("observation")
  private String observation;

  public AttendanceRosterStudentDto studentId(UUID studentId) {
    this.studentId = studentId;
    return this;
  }

  /**
   * Get studentId
   * @return studentId
  */
  @NotNull @Valid 
  @Schema(name = "student_id", required = true)
  public UUID getStudentId() {
    return studentId;
  }

  public void setStudentId(UUID studentId) {
    this.studentId = studentId;
  }

  public AttendanceRosterStudentDto fullName(String fullName) {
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

  public AttendanceRosterStudentDto email(String email) {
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

  public AttendanceRosterStudentDto studentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
    return this;
  }

  /**
   * Student number (legajo); null when the student declared none.
   * @return studentNumber
  */
  
  @Schema(name = "student_number", description = "Student number (legajo); null when the student declared none.", required = false)
  public String getStudentNumber() {
    return studentNumber;
  }

  public void setStudentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
  }

  public AttendanceRosterStudentDto statusId(UUID statusId) {
    this.statusId = statusId;
    return this;
  }

  /**
   * Present or absent status of the student in the class; null when never saved, which counts as absent.
   * @return statusId
  */
  @Valid 
  @Schema(name = "status_id", description = "Present or absent status of the student in the class; null when never saved, which counts as absent.", required = false)
  public UUID getStatusId() {
    return statusId;
  }

  public void setStatusId(UUID statusId) {
    this.statusId = statusId;
  }

  public AttendanceRosterStudentDto tagIds(List<UUID> tagIds) {
    this.tagIds = tagIds;
    return this;
  }

  public AttendanceRosterStudentDto addTagIdsItem(UUID tagIdsItem) {
    if (this.tagIds == null) {
      this.tagIds = new ArrayList<>();
    }
    this.tagIds.add(tagIdsItem);
    return this;
  }

  /**
   * Complementary statuses of the mark.
   * @return tagIds
  */
  @Valid 
  @Schema(name = "tag_ids", description = "Complementary statuses of the mark.", required = false)
  public List<UUID> getTagIds() {
    return tagIds;
  }

  public void setTagIds(List<UUID> tagIds) {
    this.tagIds = tagIds;
  }

  public AttendanceRosterStudentDto observation(String observation) {
    this.observation = observation;
    return this;
  }

  /**
   * Note of the professor about this attendance.
   * @return observation
  */
  
  @Schema(name = "observation", description = "Note of the professor about this attendance.", required = false)
  public String getObservation() {
    return observation;
  }

  public void setObservation(String observation) {
    this.observation = observation;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceRosterStudentDto attendanceRosterStudent = (AttendanceRosterStudentDto) o;
    return Objects.equals(this.studentId, attendanceRosterStudent.studentId) &&
        Objects.equals(this.fullName, attendanceRosterStudent.fullName) &&
        Objects.equals(this.email, attendanceRosterStudent.email) &&
        Objects.equals(this.studentNumber, attendanceRosterStudent.studentNumber) &&
        Objects.equals(this.statusId, attendanceRosterStudent.statusId) &&
        Objects.equals(this.tagIds, attendanceRosterStudent.tagIds) &&
        Objects.equals(this.observation, attendanceRosterStudent.observation);
  }

  @Override
  public int hashCode() {
    return Objects.hash(studentId, fullName, email, studentNumber, statusId, tagIds, observation);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceRosterStudentDto {\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    fullName: ").append(toIndentedString(fullName)).append("\n");
    sb.append("    email: ").append(toIndentedString(email)).append("\n");
    sb.append("    studentNumber: ").append(toIndentedString(studentNumber)).append("\n");
    sb.append("    statusId: ").append(toIndentedString(statusId)).append("\n");
    sb.append("    tagIds: ").append(toIndentedString(tagIds)).append("\n");
    sb.append("    observation: ").append(toIndentedString(observation)).append("\n");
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

