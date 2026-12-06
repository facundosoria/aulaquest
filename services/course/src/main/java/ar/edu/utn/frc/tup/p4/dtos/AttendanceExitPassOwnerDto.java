package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceExitPassOwnerDto
 */

@JsonTypeName("AttendanceExitPassOwner")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceExitPassOwnerDto {

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("full_name")
  private String fullName;

  @JsonProperty("student_number")
  private String studentNumber;

  @JsonProperty("avatar_url")
  private String avatarUrl;

  @JsonProperty("registered")
  private Boolean registered;

  public AttendanceExitPassOwnerDto studentId(UUID studentId) {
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

  public AttendanceExitPassOwnerDto fullName(String fullName) {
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

  public AttendanceExitPassOwnerDto studentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
    return this;
  }

  /**
   * Get studentNumber
   * @return studentNumber
  */
  
  @Schema(name = "student_number", required = false)
  public String getStudentNumber() {
    return studentNumber;
  }

  public void setStudentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
  }

  public AttendanceExitPassOwnerDto avatarUrl(String avatarUrl) {
    this.avatarUrl = avatarUrl;
    return this;
  }

  /**
   * Temporary address of the profile photo; absent when the student has none.
   * @return avatarUrl
  */
  
  @Schema(name = "avatar_url", description = "Temporary address of the profile photo; absent when the student has none.", required = false)
  public String getAvatarUrl() {
    return avatarUrl;
  }

  public void setAvatarUrl(String avatarUrl) {
    this.avatarUrl = avatarUrl;
  }

  public AttendanceExitPassOwnerDto registered(Boolean registered) {
    this.registered = registered;
    return this;
  }

  /**
   * Whether the student is present in the class.
   * @return registered
  */
  @NotNull 
  @Schema(name = "registered", description = "Whether the student is present in the class.", required = true)
  public Boolean getRegistered() {
    return registered;
  }

  public void setRegistered(Boolean registered) {
    this.registered = registered;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceExitPassOwnerDto attendanceExitPassOwner = (AttendanceExitPassOwnerDto) o;
    return Objects.equals(this.studentId, attendanceExitPassOwner.studentId) &&
        Objects.equals(this.fullName, attendanceExitPassOwner.fullName) &&
        Objects.equals(this.studentNumber, attendanceExitPassOwner.studentNumber) &&
        Objects.equals(this.avatarUrl, attendanceExitPassOwner.avatarUrl) &&
        Objects.equals(this.registered, attendanceExitPassOwner.registered);
  }

  @Override
  public int hashCode() {
    return Objects.hash(studentId, fullName, studentNumber, avatarUrl, registered);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceExitPassOwnerDto {\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    fullName: ").append(toIndentedString(fullName)).append("\n");
    sb.append("    studentNumber: ").append(toIndentedString(studentNumber)).append("\n");
    sb.append("    avatarUrl: ").append(toIndentedString(avatarUrl)).append("\n");
    sb.append("    registered: ").append(toIndentedString(registered)).append("\n");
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

