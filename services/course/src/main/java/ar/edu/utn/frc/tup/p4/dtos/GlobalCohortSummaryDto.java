package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortCountsDto;
import ar.edu.utn.frc.tup.p4.dtos.DashboardDataStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentCountsDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * GlobalCohortSummaryDto
 */

@JsonTypeName("GlobalCohortSummary")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class GlobalCohortSummaryDto {

  @JsonProperty("status")
  private DashboardDataStatusDto status;

  @JsonProperty("cohorts")
  private CohortCountsDto cohorts;

  @JsonProperty("enrollments")
  private EnrollmentCountsDto enrollments;

  @JsonProperty("professors")
  private Integer professors;

  @JsonProperty("generated_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime generatedAt;

  public GlobalCohortSummaryDto status(DashboardDataStatusDto status) {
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

  public GlobalCohortSummaryDto cohorts(CohortCountsDto cohorts) {
    this.cohorts = cohorts;
    return this;
  }

  /**
   * Get cohorts
   * @return cohorts
  */
  @NotNull @Valid 
  @Schema(name = "cohorts", required = true)
  public CohortCountsDto getCohorts() {
    return cohorts;
  }

  public void setCohorts(CohortCountsDto cohorts) {
    this.cohorts = cohorts;
  }

  public GlobalCohortSummaryDto enrollments(EnrollmentCountsDto enrollments) {
    this.enrollments = enrollments;
    return this;
  }

  /**
   * Get enrollments
   * @return enrollments
  */
  @NotNull @Valid 
  @Schema(name = "enrollments", required = true)
  public EnrollmentCountsDto getEnrollments() {
    return enrollments;
  }

  public void setEnrollments(EnrollmentCountsDto enrollments) {
    this.enrollments = enrollments;
  }

  public GlobalCohortSummaryDto professors(Integer professors) {
    this.professors = professors;
    return this;
  }

  /**
   * Distinct professors with an active assignment in a non-deleted cohort
   * @return professors
  */
  @NotNull 
  @Schema(name = "professors", description = "Distinct professors with an active assignment in a non-deleted cohort", required = true)
  public Integer getProfessors() {
    return professors;
  }

  public void setProfessors(Integer professors) {
    this.professors = professors;
  }

  public GlobalCohortSummaryDto generatedAt(OffsetDateTime generatedAt) {
    this.generatedAt = generatedAt;
    return this;
  }

  /**
   * Moment the numbers were read, ISO-8601 UTC
   * @return generatedAt
  */
  @NotNull @Valid 
  @Schema(name = "generated_at", description = "Moment the numbers were read, ISO-8601 UTC", required = true)
  public OffsetDateTime getGeneratedAt() {
    return generatedAt;
  }

  public void setGeneratedAt(OffsetDateTime generatedAt) {
    this.generatedAt = generatedAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    GlobalCohortSummaryDto globalCohortSummary = (GlobalCohortSummaryDto) o;
    return Objects.equals(this.status, globalCohortSummary.status) &&
        Objects.equals(this.cohorts, globalCohortSummary.cohorts) &&
        Objects.equals(this.enrollments, globalCohortSummary.enrollments) &&
        Objects.equals(this.professors, globalCohortSummary.professors) &&
        Objects.equals(this.generatedAt, globalCohortSummary.generatedAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(status, cohorts, enrollments, professors, generatedAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class GlobalCohortSummaryDto {\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    cohorts: ").append(toIndentedString(cohorts)).append("\n");
    sb.append("    enrollments: ").append(toIndentedString(enrollments)).append("\n");
    sb.append("    professors: ").append(toIndentedString(professors)).append("\n");
    sb.append("    generatedAt: ").append(toIndentedString(generatedAt)).append("\n");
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

