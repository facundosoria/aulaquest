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
 * Whether the numbers of a dashboard block can be read: OK, NO_DATA while there is nothing to count, INSUFFICIENT_SAMPLE when the group is below PAR-18 and the average is hidden 
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum DashboardDataStatusDto {
  
  OK("OK"),
  
  NO_DATA("NO_DATA"),
  
  INSUFFICIENT_SAMPLE("INSUFFICIENT_SAMPLE");

  private String value;

  DashboardDataStatusDto(String value) {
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
  public static DashboardDataStatusDto fromValue(String value) {
    for (DashboardDataStatusDto b : DashboardDataStatusDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

