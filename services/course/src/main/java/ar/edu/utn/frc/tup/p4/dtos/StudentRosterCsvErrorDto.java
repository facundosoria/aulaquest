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
 * StudentRosterCsvErrorDto
 */

@JsonTypeName("StudentRosterCsvError")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StudentRosterCsvErrorDto {

  @JsonProperty("row_number")
  private Long rowNumber;

  @JsonProperty("field")
  private String field;

  @JsonProperty("message")
  private String message;

  public StudentRosterCsvErrorDto rowNumber(Long rowNumber) {
    this.rowNumber = rowNumber;
    return this;
  }

  /**
   * Get rowNumber
   * @return rowNumber
  */
  
  @Schema(name = "row_number", required = false)
  public Long getRowNumber() {
    return rowNumber;
  }

  public void setRowNumber(Long rowNumber) {
    this.rowNumber = rowNumber;
  }

  public StudentRosterCsvErrorDto field(String field) {
    this.field = field;
    return this;
  }

  /**
   * Get field
   * @return field
  */
  
  @Schema(name = "field", required = false)
  public String getField() {
    return field;
  }

  public void setField(String field) {
    this.field = field;
  }

  public StudentRosterCsvErrorDto message(String message) {
    this.message = message;
    return this;
  }

  /**
   * Get message
   * @return message
  */
  
  @Schema(name = "message", required = false)
  public String getMessage() {
    return message;
  }

  public void setMessage(String message) {
    this.message = message;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    StudentRosterCsvErrorDto studentRosterCsvError = (StudentRosterCsvErrorDto) o;
    return Objects.equals(this.rowNumber, studentRosterCsvError.rowNumber) &&
        Objects.equals(this.field, studentRosterCsvError.field) &&
        Objects.equals(this.message, studentRosterCsvError.message);
  }

  @Override
  public int hashCode() {
    return Objects.hash(rowNumber, field, message);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StudentRosterCsvErrorDto {\n");
    sb.append("    rowNumber: ").append(toIndentedString(rowNumber)).append("\n");
    sb.append("    field: ").append(toIndentedString(field)).append("\n");
    sb.append("    message: ").append(toIndentedString(message)).append("\n");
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

