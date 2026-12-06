package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitScannerDto;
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
 * AttendanceExitScannerPairingDto
 */

@JsonTypeName("AttendanceExitScannerPairing")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceExitScannerPairingDto {

  @JsonProperty("scanner")
  private AttendanceExitScannerDto scanner;

  @JsonProperty("pairing_code")
  private String pairingCode;

  @JsonProperty("expires_in_seconds")
  private Integer expiresInSeconds;

  public AttendanceExitScannerPairingDto scanner(AttendanceExitScannerDto scanner) {
    this.scanner = scanner;
    return this;
  }

  /**
   * Get scanner
   * @return scanner
  */
  @NotNull @Valid 
  @Schema(name = "scanner", required = true)
  public AttendanceExitScannerDto getScanner() {
    return scanner;
  }

  public void setScanner(AttendanceExitScannerDto scanner) {
    this.scanner = scanner;
  }

  public AttendanceExitScannerPairingDto pairingCode(String pairingCode) {
    this.pairingCode = pairingCode;
    return this;
  }

  /**
   * Single-use code to show only on the screen of the professor; never returned again.
   * @return pairingCode
  */
  @NotNull 
  @Schema(name = "pairing_code", description = "Single-use code to show only on the screen of the professor; never returned again.", required = true)
  public String getPairingCode() {
    return pairingCode;
  }

  public void setPairingCode(String pairingCode) {
    this.pairingCode = pairingCode;
  }

  public AttendanceExitScannerPairingDto expiresInSeconds(Integer expiresInSeconds) {
    this.expiresInSeconds = expiresInSeconds;
    return this;
  }

  /**
   * Get expiresInSeconds
   * @return expiresInSeconds
  */
  @NotNull 
  @Schema(name = "expires_in_seconds", required = true)
  public Integer getExpiresInSeconds() {
    return expiresInSeconds;
  }

  public void setExpiresInSeconds(Integer expiresInSeconds) {
    this.expiresInSeconds = expiresInSeconds;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceExitScannerPairingDto attendanceExitScannerPairing = (AttendanceExitScannerPairingDto) o;
    return Objects.equals(this.scanner, attendanceExitScannerPairing.scanner) &&
        Objects.equals(this.pairingCode, attendanceExitScannerPairing.pairingCode) &&
        Objects.equals(this.expiresInSeconds, attendanceExitScannerPairing.expiresInSeconds);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scanner, pairingCode, expiresInSeconds);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceExitScannerPairingDto {\n");
    sb.append("    scanner: ").append(toIndentedString(scanner)).append("\n");
    sb.append("    pairingCode: ").append(toIndentedString(pairingCode)).append("\n");
    sb.append("    expiresInSeconds: ").append(toIndentedString(expiresInSeconds)).append("\n");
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

