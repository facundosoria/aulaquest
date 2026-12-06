package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.MembershipRoleDto;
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
 * CohortMembershipResponseDto
 */

@JsonTypeName("CohortMembershipResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortMembershipResponseDto {

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("cohort_status")
  private CohortStatusDto cohortStatus;

  @JsonProperty("role")
  private MembershipRoleDto role;

  @JsonProperty("can_read")
  private Boolean canRead;

  @JsonProperty("can_write")
  private Boolean canWrite;

  public CohortMembershipResponseDto courseCohortId(UUID courseCohortId) {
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

  public CohortMembershipResponseDto cohortStatus(CohortStatusDto cohortStatus) {
    this.cohortStatus = cohortStatus;
    return this;
  }

  /**
   * Get cohortStatus
   * @return cohortStatus
  */
  @Valid 
  @Schema(name = "cohort_status", required = false)
  public CohortStatusDto getCohortStatus() {
    return cohortStatus;
  }

  public void setCohortStatus(CohortStatusDto cohortStatus) {
    this.cohortStatus = cohortStatus;
  }

  public CohortMembershipResponseDto role(MembershipRoleDto role) {
    this.role = role;
    return this;
  }

  /**
   * Get role
   * @return role
  */
  @Valid 
  @Schema(name = "role", required = false)
  public MembershipRoleDto getRole() {
    return role;
  }

  public void setRole(MembershipRoleDto role) {
    this.role = role;
  }

  public CohortMembershipResponseDto canRead(Boolean canRead) {
    this.canRead = canRead;
    return this;
  }

  /**
   * Get canRead
   * @return canRead
  */
  @NotNull 
  @Schema(name = "can_read", required = true)
  public Boolean getCanRead() {
    return canRead;
  }

  public void setCanRead(Boolean canRead) {
    this.canRead = canRead;
  }

  public CohortMembershipResponseDto canWrite(Boolean canWrite) {
    this.canWrite = canWrite;
    return this;
  }

  /**
   * Get canWrite
   * @return canWrite
  */
  @NotNull 
  @Schema(name = "can_write", required = true)
  public Boolean getCanWrite() {
    return canWrite;
  }

  public void setCanWrite(Boolean canWrite) {
    this.canWrite = canWrite;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortMembershipResponseDto cohortMembershipResponse = (CohortMembershipResponseDto) o;
    return Objects.equals(this.courseCohortId, cohortMembershipResponse.courseCohortId) &&
        Objects.equals(this.cohortStatus, cohortMembershipResponse.cohortStatus) &&
        Objects.equals(this.role, cohortMembershipResponse.role) &&
        Objects.equals(this.canRead, cohortMembershipResponse.canRead) &&
        Objects.equals(this.canWrite, cohortMembershipResponse.canWrite);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseCohortId, cohortStatus, role, canRead, canWrite);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortMembershipResponseDto {\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    cohortStatus: ").append(toIndentedString(cohortStatus)).append("\n");
    sb.append("    role: ").append(toIndentedString(role)).append("\n");
    sb.append("    canRead: ").append(toIndentedString(canRead)).append("\n");
    sb.append("    canWrite: ").append(toIndentedString(canWrite)).append("\n");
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

