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
 * Adds one student to the roster by email. The roster is loaded with the institutional email alone: it is the only datum the request carries, it is what the invitation is sent to, and it is what deduplicates the row. The other columns of the CSV template have no counterpart here, so the two channels cannot end up describing the same student differently. 
 */

@Schema(name = "AddStudentRosterEntryRequest", description = "Adds one student to the roster by email. The roster is loaded with the institutional email alone: it is the only datum the request carries, it is what the invitation is sent to, and it is what deduplicates the row. The other columns of the CSV template have no counterpart here, so the two channels cannot end up describing the same student differently. ")
@JsonTypeName("AddStudentRosterEntryRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AddStudentRosterEntryRequestDto {

  @JsonProperty("institutional_email")
  private String institutionalEmail;

  public AddStudentRosterEntryRequestDto institutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
    return this;
  }

  /**
   * Institutional email of the student. Trimmed and lowercased by the service before it is stored, so casing and surrounding whitespace never create a second student. 
   * @return institutionalEmail
  */
  @NotNull @Size(min = 1, max = 150) 
  @Schema(name = "institutional_email", description = "Institutional email of the student. Trimmed and lowercased by the service before it is stored, so casing and surrounding whitespace never create a second student. ", required = true)
  public String getInstitutionalEmail() {
    return institutionalEmail;
  }

  public void setInstitutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AddStudentRosterEntryRequestDto addStudentRosterEntryRequest = (AddStudentRosterEntryRequestDto) o;
    return Objects.equals(this.institutionalEmail, addStudentRosterEntryRequest.institutionalEmail);
  }

  @Override
  public int hashCode() {
    return Objects.hash(institutionalEmail);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AddStudentRosterEntryRequestDto {\n");
    sb.append("    institutionalEmail: ").append(toIndentedString(institutionalEmail)).append("\n");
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

