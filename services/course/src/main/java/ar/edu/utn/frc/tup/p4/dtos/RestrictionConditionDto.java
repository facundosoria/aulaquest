package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionConditionTypeDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * DATE requires from, until or both. GROUP requires cohort_group_id. SECTION_COMPLETED requires requiredSectionId. Fields belonging to any other condition type are forbidden. 
 */

@Schema(name = "RestrictionCondition", description = "DATE requires from, until or both. GROUP requires cohort_group_id. SECTION_COMPLETED requires requiredSectionId. Fields belonging to any other condition type are forbidden. ")
@JsonTypeName("RestrictionCondition")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class RestrictionConditionDto {

  @JsonProperty("type")
  private RestrictionConditionTypeDto type;

  @JsonProperty("from")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime from;

  @JsonProperty("until")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime until;

  @JsonProperty("cohort_group_id")
  private UUID cohortGroupId;

  @JsonProperty("required_section_id")
  private UUID requiredSectionId;

  public RestrictionConditionDto type(RestrictionConditionTypeDto type) {
    this.type = type;
    return this;
  }

  /**
   * Get type
   * @return type
  */
  @NotNull @Valid 
  @Schema(name = "type", required = true)
  public RestrictionConditionTypeDto getType() {
    return type;
  }

  public void setType(RestrictionConditionTypeDto type) {
    this.type = type;
  }

  public RestrictionConditionDto from(OffsetDateTime from) {
    this.from = from;
    return this;
  }

  /**
   * Inclusive opening instant with an explicit UTC offset.
   * @return from
  */
  @Valid 
  @Schema(name = "from", description = "Inclusive opening instant with an explicit UTC offset.", required = false)
  public OffsetDateTime getFrom() {
    return from;
  }

  public void setFrom(OffsetDateTime from) {
    this.from = from;
  }

  public RestrictionConditionDto until(OffsetDateTime until) {
    this.until = until;
    return this;
  }

  /**
   * Exclusive closing instant with an explicit UTC offset.
   * @return until
  */
  @Valid 
  @Schema(name = "until", description = "Exclusive closing instant with an explicit UTC offset.", required = false)
  public OffsetDateTime getUntil() {
    return until;
  }

  public void setUntil(OffsetDateTime until) {
    this.until = until;
  }

  public RestrictionConditionDto cohortGroupId(UUID cohortGroupId) {
    this.cohortGroupId = cohortGroupId;
    return this;
  }

  /**
   * Active group of the same cohort as the section.
   * @return cohortGroupId
  */
  @Valid 
  @Schema(name = "cohort_group_id", description = "Active group of the same cohort as the section.", required = false)
  public UUID getCohortGroupId() {
    return cohortGroupId;
  }

  public void setCohortGroupId(UUID cohortGroupId) {
    this.cohortGroupId = cohortGroupId;
  }

  public RestrictionConditionDto requiredSectionId(UUID requiredSectionId) {
    this.requiredSectionId = requiredSectionId;
    return this;
  }

  /**
   * Active section of the same cohort that the student must complete first.
   * @return requiredSectionId
  */
  @Valid 
  @Schema(name = "required_section_id", description = "Active section of the same cohort that the student must complete first.", required = false)
  public UUID getRequiredSectionId() {
    return requiredSectionId;
  }

  public void setRequiredSectionId(UUID requiredSectionId) {
    this.requiredSectionId = requiredSectionId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    RestrictionConditionDto restrictionCondition = (RestrictionConditionDto) o;
    return Objects.equals(this.type, restrictionCondition.type) &&
        Objects.equals(this.from, restrictionCondition.from) &&
        Objects.equals(this.until, restrictionCondition.until) &&
        Objects.equals(this.cohortGroupId, restrictionCondition.cohortGroupId) &&
        Objects.equals(this.requiredSectionId, restrictionCondition.requiredSectionId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(type, from, until, cohortGroupId, requiredSectionId);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class RestrictionConditionDto {\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    from: ").append(toIndentedString(from)).append("\n");
    sb.append("    until: ").append(toIndentedString(until)).append("\n");
    sb.append("    cohortGroupId: ").append(toIndentedString(cohortGroupId)).append("\n");
    sb.append("    requiredSectionId: ").append(toIndentedString(requiredSectionId)).append("\n");
    sb.append("}");
    return sb.toString();
  }

  /**
   * Convert the given object to string with each line indented by 4 spaces
   * (except the first line).
   */
  private String toIndentedString(Object o) {
    if (o == null) {
      return "null";
    }
    return o.toString().replace("\n", "\n    ");
  }
}

