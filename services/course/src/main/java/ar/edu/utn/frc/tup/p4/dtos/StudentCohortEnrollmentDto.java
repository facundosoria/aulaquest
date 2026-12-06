package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorSummaryDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * StudentCohortEnrollmentDto
 */

@JsonTypeName("StudentCohortEnrollment")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StudentCohortEnrollmentDto {

  @JsonProperty("enrollment_id")
  private UUID enrollmentId;

  @JsonProperty("cohort_id")
  private UUID cohortId;

  @JsonProperty("course_base_name")
  private String courseBaseName;

  @JsonProperty("course_base_description")
  private String courseBaseDescription;

  @JsonProperty("cohort_status")
  private String cohortStatus;

  @JsonProperty("start_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate startDate;

  @JsonProperty("end_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate endDate;

  @JsonProperty("enrollment_status")
  private String enrollmentStatus;

  @JsonProperty("enrolled_datetime")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime enrolledDatetime;

  @JsonProperty("professors")
  @Valid
  private List<CohortProfessorSummaryDto> professors = null;

  @JsonProperty("completed_pct")
  private JsonNullable<BigDecimal> completedPct = JsonNullable.undefined();

  @JsonProperty("condition")
  private JsonNullable<String> condition = JsonNullable.undefined();

  public StudentCohortEnrollmentDto enrollmentId(UUID enrollmentId) {
    this.enrollmentId = enrollmentId;
    return this;
  }

  /**
   * Get enrollmentId
   * @return enrollmentId
  */
  @Valid 
  @Schema(name = "enrollment_id", required = false)
  public UUID getEnrollmentId() {
    return enrollmentId;
  }

  public void setEnrollmentId(UUID enrollmentId) {
    this.enrollmentId = enrollmentId;
  }

  public StudentCohortEnrollmentDto cohortId(UUID cohortId) {
    this.cohortId = cohortId;
    return this;
  }

  /**
   * Get cohortId
   * @return cohortId
  */
  @Valid 
  @Schema(name = "cohort_id", required = false)
  public UUID getCohortId() {
    return cohortId;
  }

  public void setCohortId(UUID cohortId) {
    this.cohortId = cohortId;
  }

  public StudentCohortEnrollmentDto courseBaseName(String courseBaseName) {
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

  public StudentCohortEnrollmentDto courseBaseDescription(String courseBaseDescription) {
    this.courseBaseDescription = courseBaseDescription;
    return this;
  }

  /**
   * Get courseBaseDescription
   * @return courseBaseDescription
  */
  
  @Schema(name = "course_base_description", required = false)
  public String getCourseBaseDescription() {
    return courseBaseDescription;
  }

  public void setCourseBaseDescription(String courseBaseDescription) {
    this.courseBaseDescription = courseBaseDescription;
  }

  public StudentCohortEnrollmentDto cohortStatus(String cohortStatus) {
    this.cohortStatus = cohortStatus;
    return this;
  }

  /**
   * Get cohortStatus
   * @return cohortStatus
  */
  
  @Schema(name = "cohort_status", required = false)
  public String getCohortStatus() {
    return cohortStatus;
  }

  public void setCohortStatus(String cohortStatus) {
    this.cohortStatus = cohortStatus;
  }

  public StudentCohortEnrollmentDto startDate(LocalDate startDate) {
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

  public StudentCohortEnrollmentDto endDate(LocalDate endDate) {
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

  public StudentCohortEnrollmentDto enrollmentStatus(String enrollmentStatus) {
    this.enrollmentStatus = enrollmentStatus;
    return this;
  }

  /**
   * Get enrollmentStatus
   * @return enrollmentStatus
  */
  
  @Schema(name = "enrollment_status", required = false)
  public String getEnrollmentStatus() {
    return enrollmentStatus;
  }

  public void setEnrollmentStatus(String enrollmentStatus) {
    this.enrollmentStatus = enrollmentStatus;
  }

  public StudentCohortEnrollmentDto enrolledDatetime(OffsetDateTime enrolledDatetime) {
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

  public StudentCohortEnrollmentDto professors(List<CohortProfessorSummaryDto> professors) {
    this.professors = professors;
    return this;
  }

  public StudentCohortEnrollmentDto addProfessorsItem(CohortProfessorSummaryDto professorsItem) {
    if (this.professors == null) {
      this.professors = new ArrayList<>();
    }
    this.professors.add(professorsItem);
    return this;
  }

  /**
   * Get professors
   * @return professors
  */
  @Valid 
  @Schema(name = "professors", required = false)
  public List<CohortProfessorSummaryDto> getProfessors() {
    return professors;
  }

  public void setProfessors(List<CohortProfessorSummaryDto> professors) {
    this.professors = professors;
  }

  public StudentCohortEnrollmentDto completedPct(BigDecimal completedPct) {
    this.completedPct = JsonNullable.of(completedPct);
    return this;
  }

  /**
   * Get completedPct
   * @return completedPct
  */
  @Valid 
  @Schema(name = "completed_pct", required = false)
  public JsonNullable<BigDecimal> getCompletedPct() {
    return completedPct;
  }

  public void setCompletedPct(JsonNullable<BigDecimal> completedPct) {
    this.completedPct = completedPct;
  }

  public StudentCohortEnrollmentDto condition(String condition) {
    this.condition = JsonNullable.of(condition);
    return this;
  }

  /**
   * Get condition
   * @return condition
  */
  
  @Schema(name = "condition", required = false)
  public JsonNullable<String> getCondition() {
    return condition;
  }

  public void setCondition(JsonNullable<String> condition) {
    this.condition = condition;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    StudentCohortEnrollmentDto studentCohortEnrollment = (StudentCohortEnrollmentDto) o;
    return Objects.equals(this.enrollmentId, studentCohortEnrollment.enrollmentId) &&
        Objects.equals(this.cohortId, studentCohortEnrollment.cohortId) &&
        Objects.equals(this.courseBaseName, studentCohortEnrollment.courseBaseName) &&
        Objects.equals(this.courseBaseDescription, studentCohortEnrollment.courseBaseDescription) &&
        Objects.equals(this.cohortStatus, studentCohortEnrollment.cohortStatus) &&
        Objects.equals(this.startDate, studentCohortEnrollment.startDate) &&
        Objects.equals(this.endDate, studentCohortEnrollment.endDate) &&
        Objects.equals(this.enrollmentStatus, studentCohortEnrollment.enrollmentStatus) &&
        Objects.equals(this.enrolledDatetime, studentCohortEnrollment.enrolledDatetime) &&
        Objects.equals(this.professors, studentCohortEnrollment.professors) &&
        Objects.equals(this.completedPct, studentCohortEnrollment.completedPct) &&
        Objects.equals(this.condition, studentCohortEnrollment.condition);
  }

  private static <T> boolean equalsNullable(JsonNullable<T> a, JsonNullable<T> b) {
    return a == b || (a != null && b != null && a.isPresent() && b.isPresent() && Objects.deepEquals(a.get(), b.get()));
  }

  @Override
  public int hashCode() {
    return Objects.hash(enrollmentId, cohortId, courseBaseName, courseBaseDescription, cohortStatus, startDate, endDate, enrollmentStatus, enrolledDatetime, professors, completedPct, condition);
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
    sb.append("class StudentCohortEnrollmentDto {\n");
    sb.append("    enrollmentId: ").append(toIndentedString(enrollmentId)).append("\n");
    sb.append("    cohortId: ").append(toIndentedString(cohortId)).append("\n");
    sb.append("    courseBaseName: ").append(toIndentedString(courseBaseName)).append("\n");
    sb.append("    courseBaseDescription: ").append(toIndentedString(courseBaseDescription)).append("\n");
    sb.append("    cohortStatus: ").append(toIndentedString(cohortStatus)).append("\n");
    sb.append("    startDate: ").append(toIndentedString(startDate)).append("\n");
    sb.append("    endDate: ").append(toIndentedString(endDate)).append("\n");
    sb.append("    enrollmentStatus: ").append(toIndentedString(enrollmentStatus)).append("\n");
    sb.append("    enrolledDatetime: ").append(toIndentedString(enrolledDatetime)).append("\n");
    sb.append("    professors: ").append(toIndentedString(professors)).append("\n");
    sb.append("    completedPct: ").append(toIndentedString(completedPct)).append("\n");
    sb.append("    condition: ").append(toIndentedString(condition)).append("\n");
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

