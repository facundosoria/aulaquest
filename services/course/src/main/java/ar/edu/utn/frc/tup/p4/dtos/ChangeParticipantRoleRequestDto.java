package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * ChangeParticipantRoleRequestDto
 */

@JsonTypeName("ChangeParticipantRoleRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ChangeParticipantRoleRequestDto {

  @JsonProperty("new_role")
  private CohortParticipantRoleDto newRole;

  public ChangeParticipantRoleRequestDto newRole(CohortParticipantRoleDto newRole) {
    this.newRole = newRole;
    return this;
  }

  /**
   * Get newRole
   * @return newRole
  */
  @NotNull @Valid 
  @Schema(name = "new_role", required = true)
  public CohortParticipantRoleDto getNewRole() {
    return newRole;
  }

  public void setNewRole(CohortParticipantRoleDto newRole) {
    this.newRole = newRole;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ChangeParticipantRoleRequestDto changeParticipantRoleRequest = (ChangeParticipantRoleRequestDto) o;
    return Objects.equals(this.newRole, changeParticipantRoleRequest.newRole);
  }

  @Override
  public int hashCode() {
    return Objects.hash(newRole);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ChangeParticipantRoleRequestDto {\n");
    sb.append("    newRole: ").append(toIndentedString(newRole)).append("\n");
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

