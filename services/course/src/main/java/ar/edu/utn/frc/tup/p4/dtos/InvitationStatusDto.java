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
 * Where the invitation of a roster entry stands
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum InvitationStatusDto {
  
  NOT_INVITED("NOT_INVITED"),
  
  PENDING_SEND("PENDING_SEND"),
  
  QUEUED("QUEUED"),
  
  SENT("SENT"),
  
  FAILED("FAILED"),
  
  BOUNCED("BOUNCED"),
  
  REGISTERED("REGISTERED"),
  
  ENROLLED("ENROLLED"),
  
  LOCKED("LOCKED"),
  
  SKIPPED("SKIPPED");

  private String value;

  InvitationStatusDto(String value) {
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
  public static InvitationStatusDto fromValue(String value) {
    for (InvitationStatusDto b : InvitationStatusDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

