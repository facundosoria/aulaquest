package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * ProfessorSummaryDto
 */

@JsonTypeName("ProfessorSummary")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ProfessorSummaryDto {

  @JsonProperty("professor_id")
  private UUID professorId;

  @JsonProperty("role")
  private String role;

  @JsonProperty("institutional_email")
  private String institutionalEmail;

  @JsonProperty("full_name")
  private String fullName;

  public ProfessorSummaryDto professorId(UUID professorId) {
    this.professorId = professorId;
    return this;
  }

  /**
   * Get professorId
   * @return professorId
  */
  @Valid 
  @Schema(name = "professor_id", required = false)
  public UUID getProfessorId() {
    return professorId;
  }

  public void setProfessorId(UUID professorId) {
    this.professorId = professorId;
  }

  public ProfessorSummaryDto role(String role) {
    this.role = role;
    return this;
  }

  /**
   * Get role
   * @return role
  */
  
  @Schema(name = "role", required = false)
  public String getRole() {
    return role;
  }

  public void setRole(String role) {
    this.role = role;
  }

  public ProfessorSummaryDto institutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
    return this;
  }

  /**
   * Get institutionalEmail
   * @return institutionalEmail
  */
  
  @Schema(name = "institutional_email", required = false)
  public String getInstitutionalEmail() {
    return institutionalEmail;
  }

  public void setInstitutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
  }

  public ProfessorSummaryDto fullName(String fullName) {
    this.fullName = fullName;
    return this;
  }

  /**
   * Get fullName
   * @return fullName
  */
  
  @Schema(name = "full_name", required = false)
  public String getFullName() {
    return fullName;
  }

  public void setFullName(String fullName) {
    this.fullName = fullName;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ProfessorSummaryDto professorSummary = (ProfessorSummaryDto) o;
    return Objects.equals(this.professorId, professorSummary.professorId) &&
        Objects.equals(this.role, professorSummary.role) &&
        Objects.equals(this.institutionalEmail, professorSummary.institutionalEmail) &&
        Objects.equals(this.fullName, professorSummary.fullName);
  }

  @Override
  public int hashCode() {
    return Objects.hash(professorId, role, institutionalEmail, fullName);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ProfessorSummaryDto {\n");
    sb.append("    professorId: ").append(toIndentedString(professorId)).append("\n");
    sb.append("    role: ").append(toIndentedString(role)).append("\n");
    sb.append("    institutionalEmail: ").append(toIndentedString(institutionalEmail)).append("\n");
    sb.append("    fullName: ").append(toIndentedString(fullName)).append("\n");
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

