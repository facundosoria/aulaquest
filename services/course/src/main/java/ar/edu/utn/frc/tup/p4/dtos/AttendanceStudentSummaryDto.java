package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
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
 * AttendanceStudentSummaryDto
 */

@JsonTypeName("AttendanceStudentSummary")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceStudentSummaryDto {

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("from")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate from;

  @JsonProperty("to")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate to;

  @JsonProperty("present")
  private BigDecimal present;

  @JsonProperty("total")
  private Integer total;

  @JsonProperty("attendance_percent")
  private BigDecimal attendancePercent;

  public AttendanceStudentSummaryDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @NotNull @Valid 
  @Schema(name = "course_cohort_id", required = true)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public AttendanceStudentSummaryDto studentId(UUID studentId) {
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

  public AttendanceStudentSummaryDto from(LocalDate from) {
    this.from = from;
    return this;
  }

  /**
   * Get from
   * @return from
  */
  @NotNull @Valid 
  @Schema(name = "from", required = true)
  public LocalDate getFrom() {
    return from;
  }

  public void setFrom(LocalDate from) {
    this.from = from;
  }

  public AttendanceStudentSummaryDto to(LocalDate to) {
    this.to = to;
    return this;
  }

  /**
   * Get to
   * @return to
  */
  @NotNull @Valid 
  @Schema(name = "to", required = true)
  public LocalDate getTo() {
    return to;
  }

  public void setTo(LocalDate to) {
    this.to = to;
  }

  public AttendanceStudentSummaryDto present(BigDecimal present) {
    this.present = present;
    return this;
  }

  /**
   * Sum of the status values the student got in the counted classes; a late mark worth 0.5 adds half a class.
   * @return present
  */
  @NotNull @Valid 
  @Schema(name = "present", description = "Sum of the status values the student got in the counted classes; a late mark worth 0.5 adds half a class.", required = true)
  public BigDecimal getPresent() {
    return present;
  }

  public void setPresent(BigDecimal present) {
    this.present = present;
  }

  public AttendanceStudentSummaryDto total(Integer total) {
    this.total = total;
    return this;
  }

  /**
   * Classes of the range that count in the metrics.
   * @return total
  */
  @NotNull 
  @Schema(name = "total", description = "Classes of the range that count in the metrics.", required = true)
  public Integer getTotal() {
    return total;
  }

  public void setTotal(Integer total) {
    this.total = total;
  }

  public AttendanceStudentSummaryDto attendancePercent(BigDecimal attendancePercent) {
    this.attendancePercent = attendancePercent;
    return this;
  }

  /**
   * present * 100 / total, rounded to two decimals. Null when there are no counted classes.
   * @return attendancePercent
  */
  @Valid 
  @Schema(name = "attendance_percent", description = "present * 100 / total, rounded to two decimals. Null when there are no counted classes.", required = false)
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
    AttendanceStudentSummaryDto attendanceStudentSummary = (AttendanceStudentSummaryDto) o;
    return Objects.equals(this.courseCohortId, attendanceStudentSummary.courseCohortId) &&
        Objects.equals(this.studentId, attendanceStudentSummary.studentId) &&
        Objects.equals(this.from, attendanceStudentSummary.from) &&
        Objects.equals(this.to, attendanceStudentSummary.to) &&
        Objects.equals(this.present, attendanceStudentSummary.present) &&
        Objects.equals(this.total, attendanceStudentSummary.total) &&
        Objects.equals(this.attendancePercent, attendanceStudentSummary.attendancePercent);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseCohortId, studentId, from, to, present, total, attendancePercent);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceStudentSummaryDto {\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    from: ").append(toIndentedString(from)).append("\n");
    sb.append("    to: ").append(toIndentedString(to)).append("\n");
    sb.append("    present: ").append(toIndentedString(present)).append("\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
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

