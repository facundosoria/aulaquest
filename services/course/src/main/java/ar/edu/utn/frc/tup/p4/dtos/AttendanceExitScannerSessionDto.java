package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassStatusDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceExitScannerSessionDto
 */

@JsonTypeName("AttendanceExitScannerSession")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceExitScannerSessionDto {

  @JsonProperty("class_id")
  private UUID classId;

  @JsonProperty("class_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate classDate;

  @JsonProperty("label")
  private String label;

  @JsonProperty("class_status")
  private AttendanceClassStatusDto classStatus;

  @JsonProperty("number")
  private Integer number;

  public AttendanceExitScannerSessionDto classId(UUID classId) {
    this.classId = classId;
    return this;
  }

  /**
   * Get classId
   * @return classId
  */
  @NotNull @Valid 
  @Schema(name = "class_id", required = true)
  public UUID getClassId() {
    return classId;
  }

  public void setClassId(UUID classId) {
    this.classId = classId;
  }

  public AttendanceExitScannerSessionDto classDate(LocalDate classDate) {
    this.classDate = classDate;
    return this;
  }

  /**
   * Get classDate
   * @return classDate
  */
  @NotNull @Valid 
  @Schema(name = "class_date", required = true)
  public LocalDate getClassDate() {
    return classDate;
  }

  public void setClassDate(LocalDate classDate) {
    this.classDate = classDate;
  }

  public AttendanceExitScannerSessionDto label(String label) {
    this.label = label;
    return this;
  }

  /**
   * Get label
   * @return label
  */
  
  @Schema(name = "label", required = false)
  public String getLabel() {
    return label;
  }

  public void setLabel(String label) {
    this.label = label;
  }

  public AttendanceExitScannerSessionDto classStatus(AttendanceClassStatusDto classStatus) {
    this.classStatus = classStatus;
    return this;
  }

  /**
   * Get classStatus
   * @return classStatus
  */
  @NotNull @Valid 
  @Schema(name = "class_status", required = true)
  public AttendanceClassStatusDto getClassStatus() {
    return classStatus;
  }

  public void setClassStatus(AttendanceClassStatusDto classStatus) {
    this.classStatus = classStatus;
  }

  public AttendanceExitScannerSessionDto number(Integer number) {
    this.number = number;
    return this;
  }

  /**
   * Order of this phone in the class.
   * @return number
  */
  @NotNull 
  @Schema(name = "number", description = "Order of this phone in the class.", required = true)
  public Integer getNumber() {
    return number;
  }

  public void setNumber(Integer number) {
    this.number = number;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceExitScannerSessionDto attendanceExitScannerSession = (AttendanceExitScannerSessionDto) o;
    return Objects.equals(this.classId, attendanceExitScannerSession.classId) &&
        Objects.equals(this.classDate, attendanceExitScannerSession.classDate) &&
        Objects.equals(this.label, attendanceExitScannerSession.label) &&
        Objects.equals(this.classStatus, attendanceExitScannerSession.classStatus) &&
        Objects.equals(this.number, attendanceExitScannerSession.number);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classId, classDate, label, classStatus, number);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceExitScannerSessionDto {\n");
    sb.append("    classId: ").append(toIndentedString(classId)).append("\n");
    sb.append("    classDate: ").append(toIndentedString(classDate)).append("\n");
    sb.append("    label: ").append(toIndentedString(label)).append("\n");
    sb.append("    classStatus: ").append(toIndentedString(classStatus)).append("\n");
    sb.append("    number: ").append(toIndentedString(number)).append("\n");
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

