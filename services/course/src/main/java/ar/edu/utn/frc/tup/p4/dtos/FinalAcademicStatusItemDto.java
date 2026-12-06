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
 * FinalAcademicStatusItemDto
 */

@JsonTypeName("FinalAcademicStatusItem")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class FinalAcademicStatusItemDto {

  @JsonProperty("enrollment_id")
  private UUID enrollmentId;

  @JsonProperty("final_academic_status")
  private String finalAcademicStatus;

  public FinalAcademicStatusItemDto enrollmentId(UUID enrollmentId) {
    this.enrollmentId = enrollmentId;
    return this;
  }

  /**
   * Enrollment of the cohort whose final academic status is set
   * @return enrollmentId
  */
  @NotNull @Valid 
  @Schema(name = "enrollment_id", description = "Enrollment of the cohort whose final academic status is set", required = true)
  public UUID getEnrollmentId() {
    return enrollmentId;
  }

  public void setEnrollmentId(UUID enrollmentId) {
    this.enrollmentId = enrollmentId;
  }

  public FinalAcademicStatusItemDto finalAcademicStatus(String finalAcademicStatus) {
    this.finalAcademicStatus = finalAcademicStatus;
    return this;
  }

  /**
   * Active code of the system_parameter category FINAL_ACADEMIC_STATUS
   * @return finalAcademicStatus
  */
  @NotNull 
  @Schema(name = "final_academic_status", example = "PROMOTED", description = "Active code of the system_parameter category FINAL_ACADEMIC_STATUS", required = true)
  public String getFinalAcademicStatus() {
    return finalAcademicStatus;
  }

  public void setFinalAcademicStatus(String finalAcademicStatus) {
    this.finalAcademicStatus = finalAcademicStatus;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    FinalAcademicStatusItemDto finalAcademicStatusItem = (FinalAcademicStatusItemDto) o;
    return Objects.equals(this.enrollmentId, finalAcademicStatusItem.enrollmentId) &&
        Objects.equals(this.finalAcademicStatus, finalAcademicStatusItem.finalAcademicStatus);
  }

  @Override
  public int hashCode() {
    return Objects.hash(enrollmentId, finalAcademicStatus);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class FinalAcademicStatusItemDto {\n");
    sb.append("    enrollmentId: ").append(toIndentedString(enrollmentId)).append("\n");
    sb.append("    finalAcademicStatus: ").append(toIndentedString(finalAcademicStatus)).append("\n");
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

