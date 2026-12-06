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
 * Gets or Sets SurveyQuestionType
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum SurveyQuestionTypeDto {
  
  SCALE_UTN_STANDARD("SCALE_UTN_STANDARD"),
  
  SCALE_NPS_1_10("SCALE_NPS_1_10"),
  
  SCALE_IMPORTANCE("SCALE_IMPORTANCE"),
  
  SCALE_FREQUENCY("SCALE_FREQUENCY"),
  
  TEXT("TEXT");

  private String value;

  SurveyQuestionTypeDto(String value) {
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
  public static SurveyQuestionTypeDto fromValue(String value) {
    for (SurveyQuestionTypeDto b : SurveyQuestionTypeDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

