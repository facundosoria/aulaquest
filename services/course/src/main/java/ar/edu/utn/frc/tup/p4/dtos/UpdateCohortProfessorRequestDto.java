package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * UpdateCohortProfessorRequestDto
 */

@JsonTypeName("UpdateCohortProfessorRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateCohortProfessorRequestDto {

  @JsonProperty("active")
  private Boolean active;

  @JsonProperty("reason")
  private String reason;

  public UpdateCohortProfessorRequestDto active(Boolean active) {
    this.active = active;
    return this;
  }

  /**
   * Whether the professor assignment should remain active. Setting to false withdraws the professor.
   * @return active
  */
  
  @Schema(name = "active", description = "Whether the professor assignment should remain active. Setting to false withdraws the professor.", required = false)
  public Boolean getActive() {
    return active;
  }

  public void setActive(Boolean active) {
    this.active = active;
  }

  public UpdateCohortProfessorRequestDto reason(String reason) {
    this.reason = reason;
    return this;
  }

  /**
   * Optional reason or justification for the update or withdrawal.
   * @return reason
  */
  
  @Schema(name = "reason", description = "Optional reason or justification for the update or withdrawal.", required = false)
  public String getReason() {
    return reason;
  }

  public void setReason(String reason) {
    this.reason = reason;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    UpdateCohortProfessorRequestDto updateCohortProfessorRequest = (UpdateCohortProfessorRequestDto) o;
    return Objects.equals(this.active, updateCohortProfessorRequest.active) &&
        Objects.equals(this.reason, updateCohortProfessorRequest.reason);
  }

  @Override
  public int hashCode() {
    return Objects.hash(active, reason);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateCohortProfessorRequestDto {\n");
    sb.append("    active: ").append(toIndentedString(active)).append("\n");
    sb.append("    reason: ").append(toIndentedString(reason)).append("\n");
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

