package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * AttendanceClaimDto
 */

@JsonTypeName("AttendanceClaim")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceClaimDto {

  @JsonProperty("class_id")
  private UUID classId;

  @JsonProperty("class_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate classDate;

  @JsonProperty("label")
  private String label;

  @JsonProperty("registered")
  private Boolean registered;

  public AttendanceClaimDto classId(UUID classId) {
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

  public AttendanceClaimDto classDate(LocalDate classDate) {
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

  public AttendanceClaimDto label(String label) {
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

  public AttendanceClaimDto registered(Boolean registered) {
    this.registered = registered;
    return this;
  }

  /**
   * Whether the student already has a record in the class.
   * @return registered
  */
  @NotNull 
  @Schema(name = "registered", description = "Whether the student already has a record in the class.", required = true)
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
    AttendanceClaimDto attendanceClaim = (AttendanceClaimDto) o;
    return Objects.equals(this.classId, attendanceClaim.classId) &&
        Objects.equals(this.classDate, attendanceClaim.classDate) &&
        Objects.equals(this.label, attendanceClaim.label) &&
        Objects.equals(this.registered, attendanceClaim.registered);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classId, classDate, label, registered);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceClaimDto {\n");
    sb.append("    classId: ").append(toIndentedString(classId)).append("\n");
    sb.append("    classDate: ").append(toIndentedString(classDate)).append("\n");
    sb.append("    label: ").append(toIndentedString(label)).append("\n");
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

