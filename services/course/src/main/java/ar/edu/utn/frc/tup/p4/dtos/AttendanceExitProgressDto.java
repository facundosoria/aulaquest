package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceRosterStudentDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * How the exit of a class is going. Pending lists the students with a pass nobody scanned yet and no mark in the class (the ones marked by hand are not waiting). 
 */

@Schema(name = "AttendanceExitProgress", description = "How the exit of a class is going. Pending lists the students with a pass nobody scanned yet and no mark in the class (the ones marked by hand are not waiting). ")
@JsonTypeName("AttendanceExitProgress")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceExitProgressDto {

  @JsonProperty("issued")
  private Integer issued;

  @JsonProperty("redeemed")
  private Integer redeemed;

  @JsonProperty("pending")
  @Valid
  private List<AttendanceRosterStudentDto> pending = new ArrayList<>();

  public AttendanceExitProgressDto issued(Integer issued) {
    this.issued = issued;
    return this;
  }

  /**
   * Students who asked for their exit pass.
   * @return issued
  */
  @NotNull 
  @Schema(name = "issued", description = "Students who asked for their exit pass.", required = true)
  public Integer getIssued() {
    return issued;
  }

  public void setIssued(Integer issued) {
    this.issued = issued;
  }

  public AttendanceExitProgressDto redeemed(Integer redeemed) {
    this.redeemed = redeemed;
    return this;
  }

  /**
   * Passes already scanned.
   * @return redeemed
  */
  @NotNull 
  @Schema(name = "redeemed", description = "Passes already scanned.", required = true)
  public Integer getRedeemed() {
    return redeemed;
  }

  public void setRedeemed(Integer redeemed) {
    this.redeemed = redeemed;
  }

  public AttendanceExitProgressDto pending(List<AttendanceRosterStudentDto> pending) {
    this.pending = pending;
    return this;
  }

  public AttendanceExitProgressDto addPendingItem(AttendanceRosterStudentDto pendingItem) {
    this.pending.add(pendingItem);
    return this;
  }

  /**
   * Get pending
   * @return pending
  */
  @NotNull @Valid 
  @Schema(name = "pending", required = true)
  public List<AttendanceRosterStudentDto> getPending() {
    return pending;
  }

  public void setPending(List<AttendanceRosterStudentDto> pending) {
    this.pending = pending;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceExitProgressDto attendanceExitProgress = (AttendanceExitProgressDto) o;
    return Objects.equals(this.issued, attendanceExitProgress.issued) &&
        Objects.equals(this.redeemed, attendanceExitProgress.redeemed) &&
        Objects.equals(this.pending, attendanceExitProgress.pending);
  }

  @Override
  public int hashCode() {
    return Objects.hash(issued, redeemed, pending);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceExitProgressDto {\n");
    sb.append("    issued: ").append(toIndentedString(issued)).append("\n");
    sb.append("    redeemed: ").append(toIndentedString(redeemed)).append("\n");
    sb.append("    pending: ").append(toIndentedString(pending)).append("\n");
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

