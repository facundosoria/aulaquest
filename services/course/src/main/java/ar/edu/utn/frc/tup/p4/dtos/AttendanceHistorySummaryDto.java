package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceHistorySummaryDto
 */

@JsonTypeName("AttendanceHistorySummary")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceHistorySummaryDto {

  @JsonProperty("classes_given")
  private Integer classesGiven;

  @JsonProperty("average_attendance_percent")
  private BigDecimal averageAttendancePercent;

  @JsonProperty("flagged_count")
  private Integer flaggedCount;

  public AttendanceHistorySummaryDto classesGiven(Integer classesGiven) {
    this.classesGiven = classesGiven;
    return this;
  }

  /**
   * Classes of the cohort that count in the metrics. Every class counts, a QR class still open included: a student nobody has marked is absent until they register.
   * @return classesGiven
  */
  @NotNull 
  @Schema(name = "classes_given", description = "Classes of the cohort that count in the metrics. Every class counts, a QR class still open included: a student nobody has marked is absent until they register.", required = true)
  public Integer getClassesGiven() {
    return classesGiven;
  }

  public void setClassesGiven(Integer classesGiven) {
    this.classesGiven = classesGiven;
  }

  public AttendanceHistorySummaryDto averageAttendancePercent(BigDecimal averageAttendancePercent) {
    this.averageAttendancePercent = averageAttendancePercent;
    return this;
  }

  /**
   * Get averageAttendancePercent
   * @return averageAttendancePercent
  */
  @Valid 
  @Schema(name = "average_attendance_percent", required = false)
  public BigDecimal getAverageAttendancePercent() {
    return averageAttendancePercent;
  }

  public void setAverageAttendancePercent(BigDecimal averageAttendancePercent) {
    this.averageAttendancePercent = averageAttendancePercent;
  }

  public AttendanceHistorySummaryDto flaggedCount(Integer flaggedCount) {
    this.flaggedCount = flaggedCount;
    return this;
  }

  /**
   * Get flaggedCount
   * @return flaggedCount
  */
  @NotNull 
  @Schema(name = "flagged_count", required = true)
  public Integer getFlaggedCount() {
    return flaggedCount;
  }

  public void setFlaggedCount(Integer flaggedCount) {
    this.flaggedCount = flaggedCount;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceHistorySummaryDto attendanceHistorySummary = (AttendanceHistorySummaryDto) o;
    return Objects.equals(this.classesGiven, attendanceHistorySummary.classesGiven) &&
        Objects.equals(this.averageAttendancePercent, attendanceHistorySummary.averageAttendancePercent) &&
        Objects.equals(this.flaggedCount, attendanceHistorySummary.flaggedCount);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classesGiven, averageAttendancePercent, flaggedCount);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceHistorySummaryDto {\n");
    sb.append("    classesGiven: ").append(toIndentedString(classesGiven)).append("\n");
    sb.append("    averageAttendancePercent: ").append(toIndentedString(averageAttendancePercent)).append("\n");
    sb.append("    flaggedCount: ").append(toIndentedString(flaggedCount)).append("\n");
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

