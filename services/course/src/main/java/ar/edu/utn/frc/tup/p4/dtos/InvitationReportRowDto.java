package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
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
 * InvitationReportRowDto
 */

@JsonTypeName("InvitationReportRow")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class InvitationReportRowDto {

  @JsonProperty("roster_entry_id")
  private UUID rosterEntryId;

  @JsonProperty("institutional_email")
  private String institutionalEmail;

  @JsonProperty("invitation_status")
  private InvitationStatusDto invitationStatus;

  @JsonProperty("reason")
  private String reason;

  @JsonProperty("failed_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime failedAt;

  @JsonProperty("send_attempts")
  private Integer sendAttempts;

  public InvitationReportRowDto rosterEntryId(UUID rosterEntryId) {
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

  public InvitationReportRowDto institutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
    return this;
  }

  /**
   * Get institutionalEmail
   * @return institutionalEmail
  */
  
  @Schema(name = "institutional_email", required = false)
  public String getInstitutionalEmail() {
    return institutionalEmail;
  }

  public void setInstitutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
  }

  public InvitationReportRowDto invitationStatus(InvitationStatusDto invitationStatus) {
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

  public InvitationReportRowDto reason(String reason) {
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

  public InvitationReportRowDto failedAt(OffsetDateTime failedAt) {
    this.failedAt = failedAt;
    return this;
  }

  /**
   * Get failedAt
   * @return failedAt
  */
  @Valid 
  @Schema(name = "failed_at", required = false)
  public OffsetDateTime getFailedAt() {
    return failedAt;
  }

  public void setFailedAt(OffsetDateTime failedAt) {
    this.failedAt = failedAt;
  }

  public InvitationReportRowDto sendAttempts(Integer sendAttempts) {
    this.sendAttempts = sendAttempts;
    return this;
  }

  /**
   * Get sendAttempts
   * @return sendAttempts
  */
  
  @Schema(name = "send_attempts", required = false)
  public Integer getSendAttempts() {
    return sendAttempts;
  }

  public void setSendAttempts(Integer sendAttempts) {
    this.sendAttempts = sendAttempts;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    InvitationReportRowDto invitationReportRow = (InvitationReportRowDto) o;
    return Objects.equals(this.rosterEntryId, invitationReportRow.rosterEntryId) &&
        Objects.equals(this.institutionalEmail, invitationReportRow.institutionalEmail) &&
        Objects.equals(this.invitationStatus, invitationReportRow.invitationStatus) &&
        Objects.equals(this.reason, invitationReportRow.reason) &&
        Objects.equals(this.failedAt, invitationReportRow.failedAt) &&
        Objects.equals(this.sendAttempts, invitationReportRow.sendAttempts);
  }

  @Override
  public int hashCode() {
    return Objects.hash(rosterEntryId, institutionalEmail, invitationStatus, reason, failedAt, sendAttempts);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class InvitationReportRowDto {\n");
    sb.append("    rosterEntryId: ").append(toIndentedString(rosterEntryId)).append("\n");
    sb.append("    institutionalEmail: ").append(toIndentedString(institutionalEmail)).append("\n");
    sb.append("    invitationStatus: ").append(toIndentedString(invitationStatus)).append("\n");
    sb.append("    reason: ").append(toIndentedString(reason)).append("\n");
    sb.append("    failedAt: ").append(toIndentedString(failedAt)).append("\n");
    sb.append("    sendAttempts: ").append(toIndentedString(sendAttempts)).append("\n");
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

