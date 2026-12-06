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
 * Reason returned in the code field when a cohort cannot be archived.
 */

@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public enum CohortArchiveConflictCodeDto {
  
  COHORT_NOT_ACTIVE("COHORT_NOT_ACTIVE"),
  
  PENDING_ENROLLMENTS("PENDING_ENROLLMENTS"),
  
  MISSING_FINAL_ACADEMIC_STATUS("MISSING_FINAL_ACADEMIC_STATUS"),
  
  PENDING_BLOCKING_QUIZZES("PENDING_BLOCKING_QUIZZES"),
  
  OPEN_CHALLENGE_ATTEMPTS("OPEN_CHALLENGE_ATTEMPTS"),
  
  PENDING_LLM_EVALUATIONS("PENDING_LLM_EVALUATIONS");

  private String value;

  CohortArchiveConflictCodeDto(String value) {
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
  public static CohortArchiveConflictCodeDto fromValue(String value) {
    for (CohortArchiveConflictCodeDto b : CohortArchiveConflictCodeDto.values()) {
      if (b.value.equals(value)) {
        return b;
      }
    }
    throw new IllegalArgumentException("Unexpected value '" + value + "'");
  }
}

