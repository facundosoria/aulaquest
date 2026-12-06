package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceRankingEntryDto
 */

@JsonTypeName("AttendanceRankingEntry")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceRankingEntryDto {

  @JsonProperty("position")
  private Integer position;

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("full_name")
  private String fullName;

  @JsonProperty("attendance_percent")
  private BigDecimal attendancePercent;

  public AttendanceRankingEntryDto position(Integer position) {
    this.position = position;
    return this;
  }

  /**
   * Get position
   * @return position
  */
  @NotNull 
  @Schema(name = "position", required = true)
  public Integer getPosition() {
    return position;
  }

  public void setPosition(Integer position) {
    this.position = position;
  }

  public AttendanceRankingEntryDto studentId(UUID studentId) {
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

  public AttendanceRankingEntryDto fullName(String fullName) {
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

  public AttendanceRankingEntryDto attendancePercent(BigDecimal attendancePercent) {
    this.attendancePercent = attendancePercent;
    return this;
  }

  /**
   * Get attendancePercent
   * @return attendancePercent
  */
  @Valid 
  @Schema(name = "attendance_percent", required = false)
  public BigDecimal getAttendancePercent() {
    return attendancePercent;
  }

  public void setAttendancePercent(BigDecimal attendancePercent) {
    this.attendancePercent = attendancePercent;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceRankingEntryDto attendanceRankingEntry = (AttendanceRankingEntryDto) o;
    return Objects.equals(this.position, attendanceRankingEntry.position) &&
        Objects.equals(this.studentId, attendanceRankingEntry.studentId) &&
        Objects.equals(this.fullName, attendanceRankingEntry.fullName) &&
        Objects.equals(this.attendancePercent, attendanceRankingEntry.attendancePercent);
  }

  @Override
  public int hashCode() {
    return Objects.hash(position, studentId, fullName, attendancePercent);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceRankingEntryDto {\n");
    sb.append("    position: ").append(toIndentedString(position)).append("\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    fullName: ").append(toIndentedString(fullName)).append("\n");
    sb.append("    attendancePercent: ").append(toIndentedString(attendancePercent)).append("\n");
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

