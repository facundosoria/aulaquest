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
 * Publication status of an activity or material for a service consumer. Only PUBLISHED material is linkable; DRAFT exists but is not published yet; NOT_AVAILABLE is unpublished or given de baja and exposes no URL. 
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum MaterialPublicationStatusDto {
  
  PUBLISHED("PUBLISHED"),
  
  DRAFT("DRAFT"),
  
  NOT_AVAILABLE("NOT_AVAILABLE");

  private String value;

  MaterialPublicationStatusDto(String value) {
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
  public static MaterialPublicationStatusDto fromValue(String value) {
    for (MaterialPublicationStatusDto b : MaterialPublicationStatusDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

