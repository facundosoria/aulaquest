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
 * How a class takes attendance. In a QR_EXIT class each logged-in student shows a personal exit pass and the professor, or a phone the professor enabled, scans it to set them present. 
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum AttendanceMethodDto {
  
  MANUAL("MANUAL"),
  
  QR("QR"),
  
  QR_EXIT("QR_EXIT");

  private String value;

  AttendanceMethodDto(String value) {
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
  public static AttendanceMethodDto fromValue(String value) {
    for (AttendanceMethodDto b : AttendanceMethodDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

