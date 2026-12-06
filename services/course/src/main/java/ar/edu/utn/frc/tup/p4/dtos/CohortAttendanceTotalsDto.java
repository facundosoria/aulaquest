package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.DashboardDataStatusDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.util.Arrays;
import org.openapitools.jackson.nullable.JsonNullable;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CohortAttendanceTotalsDto
 */

@JsonTypeName("CohortAttendanceTotals")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortAttendanceTotalsDto {

  @JsonProperty("status")
  private DashboardDataStatusDto status;

  @JsonProperty("classes_given")
  private Integer classesGiven;

  @JsonProperty("average_percent")
  private JsonNullable<BigDecimal> averagePercent = JsonNullable.undefined();

  @JsonProperty("flagged_students")
  private Integer flaggedStudents;

  @JsonProperty("minimum_percent")
  private JsonNullable<Integer> minimumPercent = JsonNullable.undefined();

  @JsonProperty("max_absences")
  private JsonNullable<Integer> maxAbsences = JsonNullable.undefined();

  @JsonProperty("taken_today")
  private JsonNullable<Boolean> takenToday = JsonNullable.undefined();

  public CohortAttendanceTotalsDto status(DashboardDataStatusDto status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @NotNull @Valid 
  @Schema(name = "status", required = true)
  public DashboardDataStatusDto getStatus() {
    return status;
  }

  public void setStatus(DashboardDataStatusDto status) {
    this.status = status;
  }

  public CohortAttendanceTotalsDto classesGiven(Integer classesGiven) {
    this.classesGiven = classesGiven;
    return this;
  }

  /**
   * Classes counted in the percent
   * @return classesGiven
  */
  @NotNull 
  @Schema(name = "classes_given", description = "Classes counted in the percent", required = true)
  public Integer getClassesGiven() {
    return classesGiven;
  }

  public void setClassesGiven(Integer classesGiven) {
    this.classesGiven = classesGiven;
  }

  public CohortAttendanceTotalsDto averagePercent(BigDecimal averagePercent) {
    this.averagePercent = JsonNullable.of(averagePercent);
    return this;
  }

  /**
   * Mean attendance percent of the roster; null unless status is OK
   * @return averagePercent
  */
  @Valid 
  @Schema(name = "average_percent", description = "Mean attendance percent of the roster; null unless status is OK", required = false)
  public JsonNullable<BigDecimal> getAveragePercent() {
    return averagePercent;
  }

  public void setAveragePercent(JsonNullable<BigDecimal> averagePercent) {
    this.averagePercent = averagePercent;
  }

  public CohortAttendanceTotalsDto flaggedStudents(Integer flaggedStudents) {
    this.flaggedStudents = flaggedStudents;
    return this;
  }

  /**
   * Students that reached the absence threshold
   * @return flaggedStudents
  */
  @NotNull 
  @Schema(name = "flagged_students", description = "Students that reached the absence threshold", required = true)
  public Integer getFlaggedStudents() {
    return flaggedStudents;
  }

  public void setFlaggedStudents(Integer flaggedStudents) {
    this.flaggedStudents = flaggedStudents;
  }

  public CohortAttendanceTotalsDto minimumPercent(Integer minimumPercent) {
    this.minimumPercent = JsonNullable.of(minimumPercent);
    return this;
  }

  /**
   * Attendance a student needs, 100 minus the absence percent of the attendance settings. Null when the threshold counts absences. 
   * @return minimumPercent
  */
  
  @Schema(name = "minimum_percent", description = "Attendance a student needs, 100 minus the absence percent of the attendance settings. Null when the threshold counts absences. ", required = false)
  public JsonNullable<Integer> getMinimumPercent() {
    return minimumPercent;
  }

  public void setMinimumPercent(JsonNullable<Integer> minimumPercent) {
    this.minimumPercent = minimumPercent;
  }

  public CohortAttendanceTotalsDto maxAbsences(Integer maxAbsences) {
    this.maxAbsences = JsonNullable.of(maxAbsences);
    return this;
  }

  /**
   * Absences that flag a student, from the attendance settings. Null when the threshold is a percent. 
   * @return maxAbsences
  */
  
  @Schema(name = "max_absences", description = "Absences that flag a student, from the attendance settings. Null when the threshold is a percent. ", required = false)
  public JsonNullable<Integer> getMaxAbsences() {
    return maxAbsences;
  }

  public void setMaxAbsences(JsonNullable<Integer> maxAbsences) {
    this.maxAbsences = maxAbsences;
  }

  public CohortAttendanceTotalsDto takenToday(Boolean takenToday) {
    this.takenToday = JsonNullable.of(takenToday);
    return this;
  }

  /**
   * True when a class of the cohort was created today, in the calendar of the institution. False when today is one of the class days of the cohort without a class yet. Null when there is no class today. 
   * @return takenToday
  */
  
  @Schema(name = "taken_today", description = "True when a class of the cohort was created today, in the calendar of the institution. False when today is one of the class days of the cohort without a class yet. Null when there is no class today. ", required = false)
  public JsonNullable<Boolean> getTakenToday() {
    return takenToday;
  }

  public void setTakenToday(JsonNullable<Boolean> takenToday) {
    this.takenToday = takenToday;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortAttendanceTotalsDto cohortAttendanceTotals = (CohortAttendanceTotalsDto) o;
    return Objects.equals(this.status, cohortAttendanceTotals.status) &&
        Objects.equals(this.classesGiven, cohortAttendanceTotals.classesGiven) &&
        Objects.equals(this.averagePercent, cohortAttendanceTotals.averagePercent) &&
        Objects.equals(this.flaggedStudents, cohortAttendanceTotals.flaggedStudents) &&
        Objects.equals(this.minimumPercent, cohortAttendanceTotals.minimumPercent) &&
        Objects.equals(this.maxAbsences, cohortAttendanceTotals.maxAbsences) &&
        Objects.equals(this.takenToday, cohortAttendanceTotals.takenToday);
  }

  private static <T> boolean equalsNullable(JsonNullable<T> a, JsonNullable<T> b) {
    return a == b || (a != null && b != null && a.isPresent() && b.isPresent() && Objects.deepEquals(a.get(), b.get()));
  }

  @Override
  public int hashCode() {
    return Objects.hash(status, classesGiven, averagePercent, flaggedStudents, minimumPercent, maxAbsences, takenToday);
  }

  private static <T> int hashCodeNullable(JsonNullable<T> a) {
    if (a == null) {
      return 1;
    }
    return a.isPresent() ? Arrays.deepHashCode(new Object[]{a.get()}) : 31;
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortAttendanceTotalsDto {\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    classesGiven: ").append(toIndentedString(classesGiven)).append("\n");
    sb.append("    averagePercent: ").append(toIndentedString(averagePercent)).append("\n");
    sb.append("    flaggedStudents: ").append(toIndentedString(flaggedStudents)).append("\n");
    sb.append("    minimumPercent: ").append(toIndentedString(minimumPercent)).append("\n");
    sb.append("    maxAbsences: ").append(toIndentedString(maxAbsences)).append("\n");
    sb.append("    takenToday: ").append(toIndentedString(takenToday)).append("\n");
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

