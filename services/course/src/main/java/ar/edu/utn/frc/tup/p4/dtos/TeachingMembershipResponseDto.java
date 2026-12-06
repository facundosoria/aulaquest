package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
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
 * TeachingMembershipResponseDto
 */

@JsonTypeName("TeachingMembershipResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class TeachingMembershipResponseDto {

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("user_id")
  private UUID userId;

  @JsonProperty("active")
  private Boolean active;

  @JsonProperty("role")
  private CohortProfessorRoleDto role;

  @JsonProperty("can_write")
  private Boolean canWrite;

  public TeachingMembershipResponseDto courseCohortId(UUID courseCohortId) {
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

  public TeachingMembershipResponseDto userId(UUID userId) {
    this.userId = userId;
    return this;
  }

  /**
   * Get userId
   * @return userId
  */
  @NotNull @Valid 
  @Schema(name = "user_id", required = true)
  public UUID getUserId() {
    return userId;
  }

  public void setUserId(UUID userId) {
    this.userId = userId;
  }

  public TeachingMembershipResponseDto active(Boolean active) {
    this.active = active;
    return this;
  }

  /**
   * Get active
   * @return active
  */
  @NotNull 
  @Schema(name = "active", required = true)
  public Boolean getActive() {
    return active;
  }

  public void setActive(Boolean active) {
    this.active = active;
  }

  public TeachingMembershipResponseDto role(CohortProfessorRoleDto role) {
    this.role = role;
    return this;
  }

  /**
   * Get role
   * @return role
  */
  @NotNull @Valid 
  @Schema(name = "role", required = true)
  public CohortProfessorRoleDto getRole() {
    return role;
  }

  public void setRole(CohortProfessorRoleDto role) {
    this.role = role;
  }

  public TeachingMembershipResponseDto canWrite(Boolean canWrite) {
    this.canWrite = canWrite;
    return this;
  }

  /**
   * Whether this teaching assignment can edit the cohort.
   * @return true for GESTOR and PROFESSOR assignments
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
    TeachingMembershipResponseDto teachingMembershipResponse = (TeachingMembershipResponseDto) o;
    return Objects.equals(this.courseCohortId, teachingMembershipResponse.courseCohortId) &&
        Objects.equals(this.userId, teachingMembershipResponse.userId) &&
        Objects.equals(this.active, teachingMembershipResponse.active) &&
        Objects.equals(this.role, teachingMembershipResponse.role) &&
        Objects.equals(this.canWrite, teachingMembershipResponse.canWrite);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseCohortId, userId, active, role, canWrite);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class TeachingMembershipResponseDto {\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    userId: ").append(toIndentedString(userId)).append("\n");
    sb.append("    active: ").append(toIndentedString(active)).append("\n");
    sb.append("    role: ").append(toIndentedString(role)).append("\n");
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

