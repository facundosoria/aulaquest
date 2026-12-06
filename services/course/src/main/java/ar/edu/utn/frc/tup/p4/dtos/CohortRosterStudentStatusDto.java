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
 * Enrollment status as the participants page shows it: ACTIVE for a validated enrollment, PENDING while it waits for validation, REJECTED, and INACTIVE for a withdrawn student 
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum CohortRosterStudentStatusDto {
  
  ACTIVE("ACTIVE"),
  
  PENDING("PENDING"),
  
  REJECTED("REJECTED"),
  
  INACTIVE("INACTIVE");

  private String value;

  CohortRosterStudentStatusDto(String value) {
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
  public static CohortRosterStudentStatusDto fromValue(String value) {
    for (CohortRosterStudentStatusDto b : CohortRosterStudentStatusDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}
