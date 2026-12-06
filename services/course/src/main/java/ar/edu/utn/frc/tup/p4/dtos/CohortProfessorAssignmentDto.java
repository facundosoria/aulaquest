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
 * CohortProfessorAssignmentDto
 */

@JsonTypeName("CohortProfessorAssignment")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortProfessorAssignmentDto {

  @JsonProperty("professor_id")
  private UUID professorId;

  @JsonProperty("role")
  private CohortProfessorRoleDto role;

  public CohortProfessorAssignmentDto professorId(UUID professorId) {
    this.professorId = professorId;
    return this;
  }

  /**
   * Get professorId
   * @return professorId
  */
  @NotNull @Valid 
  @Schema(name = "professor_id", required = true)
  public UUID getProfessorId() {
    return professorId;
  }

  public void setProfessorId(UUID professorId) {
    this.professorId = professorId;
  }

  public CohortProfessorAssignmentDto role(CohortProfessorRoleDto role) {
    this.role = role;
    return this;
  }

  /**
   * Get role
   * @return role
  */
  @Valid 
  @Schema(name = "role", required = false)
  public CohortProfessorRoleDto getRole() {
    return role;
  }

  public void setRole(CohortProfessorRoleDto role) {
    this.role = role;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortProfessorAssignmentDto cohortProfessorAssignment = (CohortProfessorAssignmentDto) o;
    return Objects.equals(this.professorId, cohortProfessorAssignment.professorId) &&
        Objects.equals(this.role, cohortProfessorAssignment.role);
  }

  @Override
  public int hashCode() {
    return Objects.hash(professorId, role);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortProfessorAssignmentDto {\n");
    sb.append("    professorId: ").append(toIndentedString(professorId)).append("\n");
    sb.append("    role: ").append(toIndentedString(role)).append("\n");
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

