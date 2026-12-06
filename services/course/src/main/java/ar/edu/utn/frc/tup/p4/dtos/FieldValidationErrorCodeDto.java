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
 * Generic per-field validation code, same in every service. A field rule that is business-specific may use a prefixed code instead. 
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum FieldValidationErrorCodeDto {
  
  REQUIRED("VALIDATION_REQUIRED"),
  
  TOO_SHORT("VALIDATION_TOO_SHORT"),
  
  TOO_LONG("VALIDATION_TOO_LONG"),
  
  OUT_OF_RANGE("VALIDATION_OUT_OF_RANGE"),
  
  INVALID_FORMAT("VALIDATION_INVALID_FORMAT"),
  
  INVALID_VALUE("VALIDATION_INVALID_VALUE"),
  
  DUPLICATE("VALIDATION_DUPLICATE");

  private String value;

  FieldValidationErrorCodeDto(String value) {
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
  public static FieldValidationErrorCodeDto fromValue(String value) {
    for (FieldValidationErrorCodeDto b : FieldValidationErrorCodeDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

