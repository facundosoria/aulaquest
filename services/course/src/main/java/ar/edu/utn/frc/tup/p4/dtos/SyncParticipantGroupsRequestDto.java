package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * SyncParticipantGroupsRequestDto
 */

@JsonTypeName("SyncParticipantGroupsRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SyncParticipantGroupsRequestDto {

  @JsonProperty("cohort_group_ids")
  @Valid
  private List<UUID> cohortGroupIds = new ArrayList<>();

  public SyncParticipantGroupsRequestDto cohortGroupIds(List<UUID> cohortGroupIds) {
    this.cohortGroupIds = cohortGroupIds;
    return this;
  }

  public SyncParticipantGroupsRequestDto addCohortGroupIdsItem(UUID cohortGroupIdsItem) {
    this.cohortGroupIds.add(cohortGroupIdsItem);
    return this;
  }

  /**
   * List of cohort group identifiers the student should belong to.
   * @return cohortGroupIds
  */
  @NotNull @Valid 
  @Schema(name = "cohort_group_ids", description = "List of cohort group identifiers the student should belong to.", required = true)
  public List<UUID> getCohortGroupIds() {
    return cohortGroupIds;
  }

  public void setCohortGroupIds(List<UUID> cohortGroupIds) {
    this.cohortGroupIds = cohortGroupIds;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SyncParticipantGroupsRequestDto syncParticipantGroupsRequest = (SyncParticipantGroupsRequestDto) o;
    return Objects.equals(this.cohortGroupIds, syncParticipantGroupsRequest.cohortGroupIds);
  }

  @Override
  public int hashCode() {
    return Objects.hash(cohortGroupIds);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SyncParticipantGroupsRequestDto {\n");
    sb.append("    cohortGroupIds: ").append(toIndentedString(cohortGroupIds)).append("\n");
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

