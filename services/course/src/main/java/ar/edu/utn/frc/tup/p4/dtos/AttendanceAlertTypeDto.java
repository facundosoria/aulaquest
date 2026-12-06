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
 * Kind of suspicion alert.
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum AttendanceAlertTypeDto {
  
  SHARED_DEVICE("SHARED_DEVICE"),
  
  OTHER_STUDENT_DEVICE("OTHER_STUDENT_DEVICE"),
  
  POSSIBLE_INCOGNITO("POSSIBLE_INCOGNITO"),
  
  NEW_DEVICE("NEW_DEVICE"),
  
  NETWORK_CHANGED("NETWORK_CHANGED"),
  
  EXTERNAL_NETWORK("EXTERNAL_NETWORK");

  private String value;

  AttendanceAlertTypeDto(String value) {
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
  public static AttendanceAlertTypeDto fromValue(String value) {
    for (AttendanceAlertTypeDto b : AttendanceAlertTypeDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

