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
 * InviteProfessorRequestDto
 */

@JsonTypeName("InviteProfessorRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class InviteProfessorRequestDto {

  @JsonProperty("professor_id")
  private UUID professorId;

  @JsonProperty("rol")
  private CohortProfessorRoleDto rol;

  public InviteProfessorRequestDto professorId(UUID professorId) {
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

  public InviteProfessorRequestDto rol(CohortProfessorRoleDto rol) {
    this.rol = rol;
    return this;
  }

  /**
   * Get rol
   * @return rol
  */
  @NotNull @Valid 
  @Schema(name = "rol", required = true)
  public CohortProfessorRoleDto getRol() {
    return rol;
  }

  public void setRol(CohortProfessorRoleDto rol) {
    this.rol = rol;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    InviteProfessorRequestDto inviteProfessorRequest = (InviteProfessorRequestDto) o;
    return Objects.equals(this.professorId, inviteProfessorRequest.professorId) &&
        Objects.equals(this.rol, inviteProfessorRequest.rol);
  }

  @Override
  public int hashCode() {
    return Objects.hash(professorId, rol);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class InviteProfessorRequestDto {\n");
    sb.append("    professorId: ").append(toIndentedString(professorId)).append("\n");
    sb.append("    rol: ").append(toIndentedString(rol)).append("\n");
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

