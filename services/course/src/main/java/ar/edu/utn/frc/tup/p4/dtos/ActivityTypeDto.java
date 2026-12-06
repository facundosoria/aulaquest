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
 * Activity catalog type. The catalog keeps every type, but QUIZ is the only type enabled for creation in this release. VIDEO_EXTERNAL only appears in the cohort material batch, for an external video content. 
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum ActivityTypeDto {
  
  QUIZ("QUIZ"),
  
  FILE("FILE"),
  
  LINK("LINK"),
  
  VIDEO_EXTERNAL("VIDEO_EXTERNAL"),
  
  GITHUB_REPO("GITHUB_REPO");

  private String value;

  ActivityTypeDto(String value) {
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
  public static ActivityTypeDto fromValue(String value) {
    for (ActivityTypeDto b : ActivityTypeDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

