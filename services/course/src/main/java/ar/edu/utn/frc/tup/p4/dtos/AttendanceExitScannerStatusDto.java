package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonValue;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * PENDING while the professor shows its code, ENABLED once a phone scanned it, EXPIRED when nobody scanned it in time, REVOKED once the professor removed it. 
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum AttendanceExitScannerStatusDto {
  
  PENDING("PENDING"),
  
  ENABLED("ENABLED"),
  
  EXPIRED("EXPIRED"),
  
  REVOKED("REVOKED");

  private String value;

  AttendanceExitScannerStatusDto(String value) {
    this.value = value;
  }

  @JsonValue
  public String getValue() {
    return value;
  }

  @Override
  public String toString() {
    return String.valueOf(value);
  }

  @JsonCreator
  public static AttendanceExitScannerStatusDto fromValue(String value) {
    for (AttendanceExitScannerStatusDto b : AttendanceExitScannerStatusDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

