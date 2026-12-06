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
 * Gets or Sets SurveySectionType
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum SurveySectionTypeDto {
  
  GENERAL("GENERAL"),
  
  PER_PROFESSOR("PER_PROFESSOR"),
  
  STUDENT_SELF_ASSESSMENT("STUDENT_SELF_ASSESSMENT"),
  
  COMMENTS("COMMENTS");

  private String value;

  SurveySectionTypeDto(String value) {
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
  public static SurveySectionTypeDto fromValue(String value) {
    for (SurveySectionTypeDto b : SurveySectionTypeDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

