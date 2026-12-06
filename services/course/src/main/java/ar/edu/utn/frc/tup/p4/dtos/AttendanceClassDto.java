package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceMethodDto;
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
 * AttendanceClassDto
 */

@JsonTypeName("AttendanceClass")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceClassDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("class_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate classDate;

  @JsonProperty("label")
  private String label;

  @JsonProperty("method")
  private AttendanceMethodDto method;

  @JsonProperty("status")
  private AttendanceClassStatusDto status;

  public AttendanceClassDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @NotNull @Valid 
  @Schema(name = "id", required = true)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public AttendanceClassDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @NotNull @Valid 
  @Schema(name = "course_cohort_id", required = true)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public AttendanceClassDto classDate(LocalDate classDate) {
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

  public AttendanceClassDto label(String label) {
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

  public AttendanceClassDto method(AttendanceMethodDto method) {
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

  public AttendanceClassDto status(AttendanceClassStatusDto status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @NotNull @Valid 
  @Schema(name = "status", required = true)
  public AttendanceClassStatusDto getStatus() {
    return status;
  }

  public void setStatus(AttendanceClassStatusDto status) {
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
    AttendanceClassDto attendanceClass = (AttendanceClassDto) o;
    return Objects.equals(this.id, attendanceClass.id) &&
        Objects.equals(this.courseCohortId, attendanceClass.courseCohortId) &&
        Objects.equals(this.classDate, attendanceClass.classDate) &&
        Objects.equals(this.label, attendanceClass.label) &&
        Objects.equals(this.method, attendanceClass.method) &&
        Objects.equals(this.status, attendanceClass.status);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseCohortId, classDate, label, method, status);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceClassDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    classDate: ").append(toIndentedString(classDate)).append("\n");
    sb.append("    label: ").append(toIndentedString(label)).append("\n");
    sb.append("    method: ").append(toIndentedString(method)).append("\n");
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

