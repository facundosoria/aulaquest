package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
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
 * RejectedInvitationDto
 */

@JsonTypeName("RejectedInvitation")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class RejectedInvitationDto {

  @JsonProperty("roster_entry_id")
  private UUID rosterEntryId;

  @JsonProperty("invitation_status")
  private InvitationStatusDto invitationStatus;

  @JsonProperty("reason")
  private String reason;

  public RejectedInvitationDto rosterEntryId(UUID rosterEntryId) {
    this.rosterEntryId = rosterEntryId;
    return this;
  }

  /**
   * Get rosterEntryId
   * @return rosterEntryId
  */
  @Valid 
  @Schema(name = "roster_entry_id", required = false)
  public UUID getRosterEntryId() {
    return rosterEntryId;
  }

  public void setRosterEntryId(UUID rosterEntryId) {
    this.rosterEntryId = rosterEntryId;
  }

  public RejectedInvitationDto invitationStatus(InvitationStatusDto invitationStatus) {
    this.invitationStatus = invitationStatus;
    return this;
  }

  /**
   * Get invitationStatus
   * @return invitationStatus
  */
  @Valid 
  @Schema(name = "invitation_status", required = false)
  public InvitationStatusDto getInvitationStatus() {
    return invitationStatus;
  }

  public void setInvitationStatus(InvitationStatusDto invitationStatus) {
    this.invitationStatus = invitationStatus;
  }

  public RejectedInvitationDto reason(String reason) {
    this.reason = reason;
    return this;
  }

  /**
   * Get reason
   * @return reason
  */
  
  @Schema(name = "reason", required = false)
  public String getReason() {
    return reason;
  }

  public void setReason(String reason) {
    this.reason = reason;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    RejectedInvitationDto rejectedInvitation = (RejectedInvitationDto) o;
    return Objects.equals(this.rosterEntryId, rejectedInvitation.rosterEntryId) &&
        Objects.equals(this.invitationStatus, rejectedInvitation.invitationStatus) &&
        Objects.equals(this.reason, rejectedInvitation.reason);
  }

  @Override
  public int hashCode() {
    return Objects.hash(rosterEntryId, invitationStatus, reason);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class RejectedInvitationDto {\n");
    sb.append("    rosterEntryId: ").append(toIndentedString(rosterEntryId)).append("\n");
    sb.append("    invitationStatus: ").append(toIndentedString(invitationStatus)).append("\n");
    sb.append("    reason: ").append(toIndentedString(reason)).append("\n");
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

