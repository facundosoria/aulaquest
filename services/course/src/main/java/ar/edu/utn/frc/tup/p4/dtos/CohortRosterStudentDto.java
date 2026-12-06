package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import ar.edu.utn.frc.tup.p4.dtos.CohortRosterStudentStatusDto;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CohortRosterStudentDto
 */

@JsonTypeName("CohortRosterStudent")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortRosterStudentDto {

  @JsonProperty("name")
  private String name;

  @JsonProperty("status")
  private CohortRosterStudentStatusDto status;

  public CohortRosterStudentDto name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Display name of the student; null when the account has no name
   * @return name
  */
  
  @Schema(name = "name", description = "Display name of the student; null when the account has no name", required = true)
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public CohortRosterStudentDto status(CohortRosterStudentStatusDto status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @NotNull @Valid 
  @Schema(name = "status", required = true)
  public CohortRosterStudentStatusDto getStatus() {
    return status;
  }

  public void setStatus(CohortRosterStudentStatusDto status) {
    this.status = status;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortRosterStudentDto cohortRosterStudent = (CohortRosterStudentDto) o;
    return Objects.equals(this.name, cohortRosterStudent.name) &&
        Objects.equals(this.status, cohortRosterStudent.status);
  }

  @Override
  public int hashCode() {
    return Objects.hash(name, status);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortRosterStudentDto {\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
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
