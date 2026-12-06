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
 * What the professor decides about an alert.
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum AttendanceResolveActionDto {
  
  CONFIRM_PRESENT("CONFIRM_PRESENT"),
  
  SET_ABSENT("SET_ABSENT");

  private String value;

  AttendanceResolveActionDto(String value) {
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
  public static AttendanceResolveActionDto fromValue(String value) {
    for (AttendanceResolveActionDto b : AttendanceResolveActionDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

