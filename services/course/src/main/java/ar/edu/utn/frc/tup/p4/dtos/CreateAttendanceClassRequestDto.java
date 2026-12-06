package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceMethodDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CreateAttendanceClassRequestDto
 */

@JsonTypeName("CreateAttendanceClassRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateAttendanceClassRequestDto {

  @JsonProperty("class_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate classDate;

  @JsonProperty("method")
  private AttendanceMethodDto method;

  @JsonProperty("label")
  private String label;

  public CreateAttendanceClassRequestDto classDate(LocalDate classDate) {
    this.classDate = classDate;
    return this;
  }

  /**
   * Date of the class. Defaults to today.
   * @return classDate
  */
  @Valid 
  @Schema(name = "class_date", description = "Date of the class. Defaults to today.", required = false)
  public LocalDate getClassDate() {
    return classDate;
  }

  public void setClassDate(LocalDate classDate) {
    this.classDate = classDate;
  }

  public CreateAttendanceClassRequestDto method(AttendanceMethodDto method) {
    this.method = method;
    return this;
  }

  /**
   * Get method
   * @return method
  */
  @NotNull @Valid 
  @Schema(name = "method", required = true)
  public AttendanceMethodDto getMethod() {
    return method;
  }

  public void setMethod(AttendanceMethodDto method) {
    this.method = method;
  }

  public CreateAttendanceClassRequestDto label(String label) {
    this.label = label;
    return this;
  }

  /**
   * Optional label that tells classes of the same day apart.
   * @return label
  */
  
  @Schema(name = "label", description = "Optional label that tells classes of the same day apart.", required = false)
  public String getLabel() {
    return label;
  }

  public void setLabel(String label) {
    this.label = label;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateAttendanceClassRequestDto createAttendanceClassRequest = (CreateAttendanceClassRequestDto) o;
    return Objects.equals(this.classDate, createAttendanceClassRequest.classDate) &&
        Objects.equals(this.method, createAttendanceClassRequest.method) &&
        Objects.equals(this.label, createAttendanceClassRequest.label);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classDate, method, label);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateAttendanceClassRequestDto {\n");
    sb.append("    classDate: ").append(toIndentedString(classDate)).append("\n");
    sb.append("    method: ").append(toIndentedString(method)).append("\n");
    sb.append("    label: ").append(toIndentedString(label)).append("\n");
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

