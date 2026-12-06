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
 * AttendanceExitPassDto
 */

@JsonTypeName("AttendanceExitPass")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceExitPassDto {

  @JsonProperty("class_id")
  private UUID classId;

  @JsonProperty("class_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate classDate;

  @JsonProperty("label")
  private String label;

  @JsonProperty("class_status")
  private AttendanceClassStatusDto classStatus;

  @JsonProperty("pass")
  private String pass;

  @JsonProperty("registered")
  private Boolean registered;

  public AttendanceExitPassDto classId(UUID classId) {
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

  public AttendanceExitPassDto classDate(LocalDate classDate) {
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

  public AttendanceExitPassDto label(String label) {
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

  public AttendanceExitPassDto classStatus(AttendanceClassStatusDto classStatus) {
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

  public AttendanceExitPassDto pass(String pass) {
    this.pass = pass;
    return this;
  }

  /**
   * Value the phone of the student shows as a QR.
   * @return pass
  */
  @NotNull 
  @Schema(name = "pass", description = "Value the phone of the student shows as a QR.", required = true)
  public String getPass() {
    return pass;
  }

  public void setPass(String pass) {
    this.pass = pass;
  }

  public AttendanceExitPassDto registered(Boolean registered) {
    this.registered = registered;
    return this;
  }

  /**
   * Whether the student is present in the class.
   * @return registered
  */
  @NotNull 
  @Schema(name = "registered", description = "Whether the student is present in the class.", required = true)
  public Boolean getRegistered() {
    return registered;
  }

  public void setRegistered(Boolean registered) {
    this.registered = registered;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceExitPassDto attendanceExitPass = (AttendanceExitPassDto) o;
    return Objects.equals(this.classId, attendanceExitPass.classId) &&
        Objects.equals(this.classDate, attendanceExitPass.classDate) &&
        Objects.equals(this.label, attendanceExitPass.label) &&
        Objects.equals(this.classStatus, attendanceExitPass.classStatus) &&
        Objects.equals(this.pass, attendanceExitPass.pass) &&
        Objects.equals(this.registered, attendanceExitPass.registered);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classId, classDate, label, classStatus, pass, registered);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceExitPassDto {\n");
    sb.append("    classId: ").append(toIndentedString(classId)).append("\n");
    sb.append("    classDate: ").append(toIndentedString(classDate)).append("\n");
    sb.append("    label: ").append(toIndentedString(label)).append("\n");
    sb.append("    classStatus: ").append(toIndentedString(classStatus)).append("\n");
    sb.append("    pass: ").append(toIndentedString(pass)).append("\n");
    sb.append("    registered: ").append(toIndentedString(registered)).append("\n");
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

