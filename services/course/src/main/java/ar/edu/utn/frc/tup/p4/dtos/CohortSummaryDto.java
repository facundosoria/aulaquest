package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortAttendanceTotalsDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortSummaryLastConnectionBucketsDto;
import ar.edu.utn.frc.tup.p4.dtos.DashboardDataStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentCountsDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationSummaryDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.Arrays;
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
 * CohortSummaryDto
 */

@JsonTypeName("CohortSummary")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortSummaryDto {

  @JsonProperty("cohort_id")
  private UUID cohortId;

  @JsonProperty("cohort_status")
  private CohortStatusDto cohortStatus;

  @JsonProperty("status")
  private DashboardDataStatusDto status;

  @JsonProperty("enrollments")
  private EnrollmentCountsDto enrollments;

  @JsonProperty("invitations")
  private InvitationSummaryDto invitations;

  @JsonProperty("groups")
  private Integer groups;

  @JsonProperty("professors")
  private Integer professors;

  @JsonProperty("attendance")
  private CohortAttendanceTotalsDto attendance;

  @JsonProperty("last_connection_buckets")
  private JsonNullable<CohortSummaryLastConnectionBucketsDto> lastConnectionBuckets = JsonNullable.undefined();

  @JsonProperty("generated_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime generatedAt;

  @JsonProperty("from")
  private LocalDate from;

  @JsonProperty("to")
  private LocalDate to;

  public CohortSummaryDto cohortId(UUID cohortId) {
    this.cohortId = cohortId;
    return this;
  }

  /**
   * Get cohortId
   * @return cohortId
  */
  @NotNull @Valid 
  @Schema(name = "cohort_id", required = true)
  public UUID getCohortId() {
    return cohortId;
  }

  public void setCohortId(UUID cohortId) {
    this.cohortId = cohortId;
  }

  public CohortSummaryDto cohortStatus(CohortStatusDto cohortStatus) {
    this.cohortStatus = cohortStatus;
    return this;
  }

  /**
   * Get cohortStatus
   * @return cohortStatus
  */
  @NotNull @Valid 
  @Schema(name = "cohort_status", required = true)
  public CohortStatusDto getCohortStatus() {
    return cohortStatus;
  }

  public void setCohortStatus(CohortStatusDto cohortStatus) {
    this.cohortStatus = cohortStatus;
  }

  public CohortSummaryDto status(DashboardDataStatusDto status) {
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

  public CohortSummaryDto enrollments(EnrollmentCountsDto enrollments) {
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

  public CohortSummaryDto invitations(InvitationSummaryDto invitations) {
    this.invitations = invitations;
    return this;
  }

  /**
   * Get invitations
   * @return invitations
  */
  @NotNull @Valid 
  @Schema(name = "invitations", required = true)
  public InvitationSummaryDto getInvitations() {
    return invitations;
  }

  public void setInvitations(InvitationSummaryDto invitations) {
    this.invitations = invitations;
  }

  public CohortSummaryDto groups(Integer groups) {
    this.groups = groups;
    return this;
  }

  /**
   * Active groups of the cohort
   * @return groups
  */
  @NotNull 
  @Schema(name = "groups", description = "Active groups of the cohort", required = true)
  public Integer getGroups() {
    return groups;
  }

  public void setGroups(Integer groups) {
    this.groups = groups;
  }

  public CohortSummaryDto professors(Integer professors) {
    this.professors = professors;
    return this;
  }

  /**
   * Professors with an active assignment, of any role
   * @return professors
  */
  @NotNull 
  @Schema(name = "professors", description = "Professors with an active assignment, of any role", required = true)
  public Integer getProfessors() {
    return professors;
  }

  public void setProfessors(Integer professors) {
    this.professors = professors;
  }

  public CohortSummaryDto attendance(CohortAttendanceTotalsDto attendance) {
    this.attendance = attendance;
    return this;
  }

  /**
   * Get attendance
   * @return attendance
  */
  @NotNull @Valid 
  @Schema(name = "attendance", required = true)
  public CohortAttendanceTotalsDto getAttendance() {
    return attendance;
  }

  public void setAttendance(CohortAttendanceTotalsDto attendance) {
    this.attendance = attendance;
  }

  public CohortSummaryDto lastConnectionBuckets(CohortSummaryLastConnectionBucketsDto lastConnectionBuckets) {
    this.lastConnectionBuckets = JsonNullable.of(lastConnectionBuckets);
    return this;
  }

  /**
   * Get lastConnectionBuckets
   * @return lastConnectionBuckets
  */
  @Valid 
  @Schema(name = "last_connection_buckets", required = false)
  public JsonNullable<CohortSummaryLastConnectionBucketsDto> getLastConnectionBuckets() {
    return lastConnectionBuckets;
  }

  public void setLastConnectionBuckets(JsonNullable<CohortSummaryLastConnectionBucketsDto> lastConnectionBuckets) {
    this.lastConnectionBuckets = lastConnectionBuckets;
  }

  public CohortSummaryDto generatedAt(OffsetDateTime generatedAt) {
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

  public CohortSummaryDto from(LocalDate from) {
    this.from = from;
    return this;
  }

  /**
   * Get from
   * @return from
   */
  @Valid
  @Schema(name = "from", description = "First class date of the range, included. Null for cumulative totals; only attendance is scoped to the period.", required = false)
  public LocalDate getFrom() {
    return from;
  }

  public void setFrom(LocalDate from) {
    this.from = from;
  }

  public CohortSummaryDto to(LocalDate to) {
    this.to = to;
    return this;
  }

  /**
   * Get to
   * @return to
   */
  @Valid
  @Schema(name = "to", description = "Last class date of the range, included. Null for cumulative totals; only attendance is scoped to the period.", required = false)
  public LocalDate getTo() {
    return to;
  }

  public void setTo(LocalDate to) {
    this.to = to;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortSummaryDto cohortSummary = (CohortSummaryDto) o;
    return Objects.equals(this.cohortId, cohortSummary.cohortId) &&
        Objects.equals(this.cohortStatus, cohortSummary.cohortStatus) &&
        Objects.equals(this.status, cohortSummary.status) &&
        Objects.equals(this.enrollments, cohortSummary.enrollments) &&
        Objects.equals(this.invitations, cohortSummary.invitations) &&
        Objects.equals(this.groups, cohortSummary.groups) &&
        Objects.equals(this.professors, cohortSummary.professors) &&
        Objects.equals(this.attendance, cohortSummary.attendance) &&
        equalsNullable(this.lastConnectionBuckets, cohortSummary.lastConnectionBuckets) &&
        Objects.equals(this.from, cohortSummary.from) &&
        Objects.equals(this.to, cohortSummary.to) &&
        Objects.equals(this.generatedAt, cohortSummary.generatedAt);
  }

  private static <T> boolean equalsNullable(JsonNullable<T> a, JsonNullable<T> b) {
    return a == b || (a != null && b != null && a.isPresent() && b.isPresent() && Objects.deepEquals(a.get(), b.get()));
  }

  @Override
  public int hashCode() {
    return Objects.hash(cohortId, cohortStatus, status, enrollments, invitations, groups, professors, attendance, hashCodeNullable(lastConnectionBuckets), from, to, generatedAt);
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
    sb.append("class CohortSummaryDto {\n");
    sb.append("    cohortId: ").append(toIndentedString(cohortId)).append("\n");
    sb.append("    cohortStatus: ").append(toIndentedString(cohortStatus)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    enrollments: ").append(toIndentedString(enrollments)).append("\n");
    sb.append("    invitations: ").append(toIndentedString(invitations)).append("\n");
    sb.append("    groups: ").append(toIndentedString(groups)).append("\n");
    sb.append("    professors: ").append(toIndentedString(professors)).append("\n");
    sb.append("    attendance: ").append(toIndentedString(attendance)).append("\n");
    sb.append("    lastConnectionBuckets: ").append(toIndentedString(lastConnectionBuckets)).append("\n");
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

