package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitScannerStatusDto;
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
 * AttendanceExitScannerDto
 */

@JsonTypeName("AttendanceExitScanner")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceExitScannerDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("number")
  private Integer number;

  @JsonProperty("status")
  private AttendanceExitScannerStatusDto status;

  public AttendanceExitScannerDto id(UUID id) {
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

  public AttendanceExitScannerDto number(Integer number) {
    this.number = number;
    return this;
  }

  /**
   * Order of the phone in the class.
   * @return number
  */
  @NotNull 
  @Schema(name = "number", description = "Order of the phone in the class.", required = true)
  public Integer getNumber() {
    return number;
  }

  public void setNumber(Integer number) {
    this.number = number;
  }

  public AttendanceExitScannerDto status(AttendanceExitScannerStatusDto status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @NotNull @Valid 
  @Schema(name = "status", required = true)
  public AttendanceExitScannerStatusDto getStatus() {
    return status;
  }

  public void setStatus(AttendanceExitScannerStatusDto status) {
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
    AttendanceExitScannerDto attendanceExitScanner = (AttendanceExitScannerDto) o;
    return Objects.equals(this.id, attendanceExitScanner.id) &&
        Objects.equals(this.number, attendanceExitScanner.number) &&
        Objects.equals(this.status, attendanceExitScanner.status);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, number, status);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceExitScannerDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    number: ").append(toIndentedString(number)).append("\n");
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

