package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.InvitationKindDto;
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
 * StudentRosterEntryDto
 */

@JsonTypeName("StudentRosterEntry")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StudentRosterEntryDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("student_number")
  private String studentNumber;

  @JsonProperty("institutional_email")
  private String institutionalEmail;

  @JsonProperty("first_name")
  private String firstName;

  @JsonProperty("last_name")
  private String lastName;

  @JsonProperty("invitation_status")
  private InvitationStatusDto invitationStatus;

  @JsonProperty("invitation_kind")
  private InvitationKindDto invitationKind;

  @JsonProperty("skip_reason")
  private String skipReason;

  @JsonProperty("invited_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime invitedAt;

  @JsonProperty("last_sent_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime lastSentAt;

  @JsonProperty("link_expires_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime linkExpiresAt;

  @JsonProperty("link_expired")
  private Boolean linkExpired;

  @JsonProperty("registered_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime registeredAt;

  @JsonProperty("bounced_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime bouncedAt;

  @JsonProperty("bounce_reason")
  private String bounceReason;

  @JsonProperty("send_attempts")
  private Integer sendAttempts;

  public StudentRosterEntryDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Identifier of the roster entry, used to invite it again
   * @return id
  */
  @Valid 
  @Schema(name = "id", description = "Identifier of the roster entry, used to invite it again", required = false)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public StudentRosterEntryDto studentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
    return this;
  }

  /**
   * Institutional student number; absent when the roster was loaded with emails only 
   * @return studentNumber
  */
  
  @Schema(name = "student_number", description = "Institutional student number; absent when the roster was loaded with emails only ", required = false)
  public String getStudentNumber() {
    return studentNumber;
  }

  public void setStudentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
  }

  public StudentRosterEntryDto institutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
    return this;
  }

  /**
   * Institutional email of the student
   * @return institutionalEmail
  */
  
  @Schema(name = "institutional_email", description = "Institutional email of the student", required = false)
  public String getInstitutionalEmail() {
    return institutionalEmail;
  }

  public void setInstitutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
  }

  public StudentRosterEntryDto firstName(String firstName) {
    this.firstName = firstName;
    return this;
  }

  /**
   * First name of the student; absent when the roster was uploaded before the name columns existed 
   * @return firstName
  */
  
  @Schema(name = "first_name", description = "First name of the student; absent when the roster was uploaded before the name columns existed ", required = false)
  public String getFirstName() {
    return firstName;
  }

  public void setFirstName(String firstName) {
    this.firstName = firstName;
  }

  public StudentRosterEntryDto lastName(String lastName) {
    this.lastName = lastName;
    return this;
  }

  /**
   * Last name of the student; absent when the roster was uploaded before the name columns existed 
   * @return lastName
  */
  
  @Schema(name = "last_name", description = "Last name of the student; absent when the roster was uploaded before the name columns existed ", required = false)
  public String getLastName() {
    return lastName;
  }

  public void setLastName(String lastName) {
    this.lastName = lastName;
  }

  public StudentRosterEntryDto invitationStatus(InvitationStatusDto invitationStatus) {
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

  public StudentRosterEntryDto invitationKind(InvitationKindDto invitationKind) {
    this.invitationKind = invitationKind;
    return this;
  }

  /**
   * Get invitationKind
   * @return invitationKind
  */
  @Valid 
  @Schema(name = "invitation_kind", required = false)
  public InvitationKindDto getInvitationKind() {
    return invitationKind;
  }

  public void setInvitationKind(InvitationKindDto invitationKind) {
    this.invitationKind = invitationKind;
  }

  public StudentRosterEntryDto skipReason(String skipReason) {
    this.skipReason = skipReason;
    return this;
  }

  /**
   * Why the users service will not invite the entry
   * @return skipReason
  */
  
  @Schema(name = "skip_reason", description = "Why the users service will not invite the entry", required = false)
  public String getSkipReason() {
    return skipReason;
  }

  public void setSkipReason(String skipReason) {
    this.skipReason = skipReason;
  }

  public StudentRosterEntryDto invitedAt(OffsetDateTime invitedAt) {
    this.invitedAt = invitedAt;
    return this;
  }

  /**
   * Get invitedAt
   * @return invitedAt
  */
  @Valid 
  @Schema(name = "invited_at", required = false)
  public OffsetDateTime getInvitedAt() {
    return invitedAt;
  }

  public void setInvitedAt(OffsetDateTime invitedAt) {
    this.invitedAt = invitedAt;
  }

  public StudentRosterEntryDto lastSentAt(OffsetDateTime lastSentAt) {
    this.lastSentAt = lastSentAt;
    return this;
  }

  /**
   * When Notifications reported the last mail as sent
   * @return lastSentAt
  */
  @Valid 
  @Schema(name = "last_sent_at", description = "When Notifications reported the last mail as sent", required = false)
  public OffsetDateTime getLastSentAt() {
    return lastSentAt;
  }

  public void setLastSentAt(OffsetDateTime lastSentAt) {
    this.lastSentAt = lastSentAt;
  }

  public StudentRosterEntryDto linkExpiresAt(OffsetDateTime linkExpiresAt) {
    this.linkExpiresAt = linkExpiresAt;
    return this;
  }

  /**
   * Get linkExpiresAt
   * @return linkExpiresAt
  */
  @Valid 
  @Schema(name = "link_expires_at", required = false)
  public OffsetDateTime getLinkExpiresAt() {
    return linkExpiresAt;
  }

  public void setLinkExpiresAt(OffsetDateTime linkExpiresAt) {
    this.linkExpiresAt = linkExpiresAt;
  }

  public StudentRosterEntryDto linkExpired(Boolean linkExpired) {
    this.linkExpired = linkExpired;
    return this;
  }

  /**
   * True when the link expired before the student enrolled
   * @return linkExpired
  */
  
  @Schema(name = "link_expired", description = "True when the link expired before the student enrolled", required = false)
  public Boolean getLinkExpired() {
    return linkExpired;
  }

  public void setLinkExpired(Boolean linkExpired) {
    this.linkExpired = linkExpired;
  }

  public StudentRosterEntryDto registeredAt(OffsetDateTime registeredAt) {
    this.registeredAt = registeredAt;
    return this;
  }

  /**
   * Get registeredAt
   * @return registeredAt
  */
  @Valid 
  @Schema(name = "registered_at", required = false)
  public OffsetDateTime getRegisteredAt() {
    return registeredAt;
  }

  public void setRegisteredAt(OffsetDateTime registeredAt) {
    this.registeredAt = registeredAt;
  }

  public StudentRosterEntryDto bouncedAt(OffsetDateTime bouncedAt) {
    this.bouncedAt = bouncedAt;
    return this;
  }

  /**
   * Get bouncedAt
   * @return bouncedAt
  */
  @Valid 
  @Schema(name = "bounced_at", required = false)
  public OffsetDateTime getBouncedAt() {
    return bouncedAt;
  }

  public void setBouncedAt(OffsetDateTime bouncedAt) {
    this.bouncedAt = bouncedAt;
  }

  public StudentRosterEntryDto bounceReason(String bounceReason) {
    this.bounceReason = bounceReason;
    return this;
  }

  /**
   * Get bounceReason
   * @return bounceReason
  */
  
  @Schema(name = "bounce_reason", required = false)
  public String getBounceReason() {
    return bounceReason;
  }

  public void setBounceReason(String bounceReason) {
    this.bounceReason = bounceReason;
  }

  public StudentRosterEntryDto sendAttempts(Integer sendAttempts) {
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
    StudentRosterEntryDto studentRosterEntry = (StudentRosterEntryDto) o;
    return Objects.equals(this.id, studentRosterEntry.id) &&
        Objects.equals(this.studentNumber, studentRosterEntry.studentNumber) &&
        Objects.equals(this.institutionalEmail, studentRosterEntry.institutionalEmail) &&
        Objects.equals(this.firstName, studentRosterEntry.firstName) &&
        Objects.equals(this.lastName, studentRosterEntry.lastName) &&
        Objects.equals(this.invitationStatus, studentRosterEntry.invitationStatus) &&
        Objects.equals(this.invitationKind, studentRosterEntry.invitationKind) &&
        Objects.equals(this.skipReason, studentRosterEntry.skipReason) &&
        Objects.equals(this.invitedAt, studentRosterEntry.invitedAt) &&
        Objects.equals(this.lastSentAt, studentRosterEntry.lastSentAt) &&
        Objects.equals(this.linkExpiresAt, studentRosterEntry.linkExpiresAt) &&
        Objects.equals(this.linkExpired, studentRosterEntry.linkExpired) &&
        Objects.equals(this.registeredAt, studentRosterEntry.registeredAt) &&
        Objects.equals(this.bouncedAt, studentRosterEntry.bouncedAt) &&
        Objects.equals(this.bounceReason, studentRosterEntry.bounceReason) &&
        Objects.equals(this.sendAttempts, studentRosterEntry.sendAttempts);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, studentNumber, institutionalEmail, firstName, lastName, invitationStatus, invitationKind, skipReason, invitedAt, lastSentAt, linkExpiresAt, linkExpired, registeredAt, bouncedAt, bounceReason, sendAttempts);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StudentRosterEntryDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    studentNumber: ").append(toIndentedString(studentNumber)).append("\n");
    sb.append("    institutionalEmail: ").append(toIndentedString(institutionalEmail)).append("\n");
    sb.append("    firstName: ").append(toIndentedString(firstName)).append("\n");
    sb.append("    lastName: ").append(toIndentedString(lastName)).append("\n");
    sb.append("    invitationStatus: ").append(toIndentedString(invitationStatus)).append("\n");
    sb.append("    invitationKind: ").append(toIndentedString(invitationKind)).append("\n");
    sb.append("    skipReason: ").append(toIndentedString(skipReason)).append("\n");
    sb.append("    invitedAt: ").append(toIndentedString(invitedAt)).append("\n");
    sb.append("    lastSentAt: ").append(toIndentedString(lastSentAt)).append("\n");
    sb.append("    linkExpiresAt: ").append(toIndentedString(linkExpiresAt)).append("\n");
    sb.append("    linkExpired: ").append(toIndentedString(linkExpired)).append("\n");
    sb.append("    registeredAt: ").append(toIndentedString(registeredAt)).append("\n");
    sb.append("    bouncedAt: ").append(toIndentedString(bouncedAt)).append("\n");
    sb.append("    bounceReason: ").append(toIndentedString(bounceReason)).append("\n");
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

