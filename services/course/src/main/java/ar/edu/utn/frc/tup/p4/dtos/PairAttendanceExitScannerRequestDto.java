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
 * PairAttendanceExitScannerRequestDto
 */

@JsonTypeName("PairAttendanceExitScannerRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class PairAttendanceExitScannerRequestDto {

  @JsonProperty("class_id")
  private UUID classId;

  @JsonProperty("code")
  private String code;

  public PairAttendanceExitScannerRequestDto classId(UUID classId) {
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

  public PairAttendanceExitScannerRequestDto code(String code) {
    this.code = code;
    return this;
  }

  /**
   * Get code
   * @return code
  */
  @NotNull @Pattern(regexp = "^[0-9a-f]{32}$") 
  @Schema(name = "code", required = true)
  public String getCode() {
    return code;
  }

  public void setCode(String code) {
    this.code = code;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    PairAttendanceExitScannerRequestDto pairAttendanceExitScannerRequest = (PairAttendanceExitScannerRequestDto) o;
    return Objects.equals(this.classId, pairAttendanceExitScannerRequest.classId) &&
        Objects.equals(this.code, pairAttendanceExitScannerRequest.code);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classId, code);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class PairAttendanceExitScannerRequestDto {\n");
    sb.append("    classId: ").append(toIndentedString(classId)).append("\n");
    sb.append("    code: ").append(toIndentedString(code)).append("\n");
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

