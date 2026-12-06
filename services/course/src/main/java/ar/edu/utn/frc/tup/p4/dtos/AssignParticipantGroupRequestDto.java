package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AssignParticipantGroupRequestDto
 */

@JsonTypeName("AssignParticipantGroupRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AssignParticipantGroupRequestDto {

  @JsonProperty("cohort_group_id")
  private UUID cohortGroupId;

  public AssignParticipantGroupRequestDto cohortGroupId(UUID cohortGroupId) {
    this.cohortGroupId = cohortGroupId;
    return this;
  }

  /**
   * Get cohortGroupId
   * @return cohortGroupId
  */
  @NotNull @Valid 
  @Schema(name = "cohort_group_id", required = true)
  public UUID getCohortGroupId() {
    return cohortGroupId;
  }

  public void setCohortGroupId(UUID cohortGroupId) {
    this.cohortGroupId = cohortGroupId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AssignParticipantGroupRequestDto assignParticipantGroupRequest = (AssignParticipantGroupRequestDto) o;
    return Objects.equals(this.cohortGroupId, assignParticipantGroupRequest.cohortGroupId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(cohortGroupId);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AssignParticipantGroupRequestDto {\n");
    sb.append("    cohortGroupId: ").append(toIndentedString(cohortGroupId)).append("\n");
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

