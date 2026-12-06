package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceResolveActionDto;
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
 * ResolveAttendanceAlertRequestDto
 */

@JsonTypeName("ResolveAttendanceAlertRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ResolveAttendanceAlertRequestDto {

  @JsonProperty("action")
  private AttendanceResolveActionDto action;

  @JsonProperty("student_id")
  private UUID studentId;

  public ResolveAttendanceAlertRequestDto action(AttendanceResolveActionDto action) {
    this.action = action;
    return this;
  }

  /**
   * Get action
   * @return action
  */
  @NotNull @Valid 
  @Schema(name = "action", required = true)
  public AttendanceResolveActionDto getAction() {
    return action;
  }

  public void setAction(AttendanceResolveActionDto action) {
    this.action = action;
  }

  public ResolveAttendanceAlertRequestDto studentId(UUID studentId) {
    this.studentId = studentId;
    return this;
  }

  /**
   * Student to set absent when the alert involves two. Defaults to the main one.
   * @return studentId
  */
  @Valid 
  @Schema(name = "student_id", description = "Student to set absent when the alert involves two. Defaults to the main one.", required = false)
  public UUID getStudentId() {
    return studentId;
  }

  public void setStudentId(UUID studentId) {
    this.studentId = studentId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ResolveAttendanceAlertRequestDto resolveAttendanceAlertRequest = (ResolveAttendanceAlertRequestDto) o;
    return Objects.equals(this.action, resolveAttendanceAlertRequest.action) &&
        Objects.equals(this.studentId, resolveAttendanceAlertRequest.studentId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(action, studentId);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ResolveAttendanceAlertRequestDto {\n");
    sb.append("    action: ").append(toIndentedString(action)).append("\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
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

