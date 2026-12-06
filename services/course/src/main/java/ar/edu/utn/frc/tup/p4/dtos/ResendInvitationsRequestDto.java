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
 * ResendInvitationsRequestDto
 */

@JsonTypeName("ResendInvitationsRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ResendInvitationsRequestDto {

  @JsonProperty("roster_entry_ids")
  @Valid
  private List<UUID> rosterEntryIds = new ArrayList<>();

  public ResendInvitationsRequestDto rosterEntryIds(List<UUID> rosterEntryIds) {
    this.rosterEntryIds = rosterEntryIds;
    return this;
  }

  public ResendInvitationsRequestDto addRosterEntryIdsItem(UUID rosterEntryIdsItem) {
    this.rosterEntryIds.add(rosterEntryIdsItem);
    return this;
  }

  /**
   * Get rosterEntryIds
   * @return rosterEntryIds
  */
  @NotNull @Valid @Size(min = 1, max = 350) 
  @Schema(name = "roster_entry_ids", required = true)
  public List<UUID> getRosterEntryIds() {
    return rosterEntryIds;
  }

  public void setRosterEntryIds(List<UUID> rosterEntryIds) {
    this.rosterEntryIds = rosterEntryIds;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ResendInvitationsRequestDto resendInvitationsRequest = (ResendInvitationsRequestDto) o;
    return Objects.equals(this.rosterEntryIds, resendInvitationsRequest.rosterEntryIds);
  }

  @Override
  public int hashCode() {
    return Objects.hash(rosterEntryIds);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ResendInvitationsRequestDto {\n");
    sb.append("    rosterEntryIds: ").append(toIndentedString(rosterEntryIds)).append("\n");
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

