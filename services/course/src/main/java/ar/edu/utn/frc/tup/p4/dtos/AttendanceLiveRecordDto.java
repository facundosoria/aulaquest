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
 * AttendanceLiveRecordDto
 */

@JsonTypeName("AttendanceLiveRecord")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceLiveRecordDto {

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("status_id")
  private UUID statusId;

  public AttendanceLiveRecordDto studentId(UUID studentId) {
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

  public AttendanceLiveRecordDto statusId(UUID statusId) {
    this.statusId = statusId;
    return this;
  }

  /**
   * Get statusId
   * @return statusId
  */
  @NotNull @Valid 
  @Schema(name = "status_id", required = true)
  public UUID getStatusId() {
    return statusId;
  }

  public void setStatusId(UUID statusId) {
    this.statusId = statusId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceLiveRecordDto attendanceLiveRecord = (AttendanceLiveRecordDto) o;
    return Objects.equals(this.studentId, attendanceLiveRecord.studentId) &&
        Objects.equals(this.statusId, attendanceLiveRecord.statusId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(studentId, statusId);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceLiveRecordDto {\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    statusId: ").append(toIndentedString(statusId)).append("\n");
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

