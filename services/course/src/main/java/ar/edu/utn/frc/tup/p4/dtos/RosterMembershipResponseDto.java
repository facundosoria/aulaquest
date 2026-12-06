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
 * RosterMembershipResponseDto
 */

@JsonTypeName("RosterMembershipResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class RosterMembershipResponseDto {

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("organization_id")
  private UUID organizationId;

  @JsonProperty("email")
  private String email;

  @JsonProperty("member")
  private Boolean member;

  public RosterMembershipResponseDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @NotNull @Valid 
  @Schema(name = "course_cohort_id", required = true)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public RosterMembershipResponseDto organizationId(UUID organizationId) {
    this.organizationId = organizationId;
    return this;
  }

  /**
   * Organization of the cohort that owns the invitation code
   * @return organizationId
  */
  @Valid 
  @Schema(name = "organization_id", description = "Organization of the cohort that owns the invitation code", required = false)
  public UUID getOrganizationId() {
    return organizationId;
  }

  public void setOrganizationId(UUID organizationId) {
    this.organizationId = organizationId;
  }

  public RosterMembershipResponseDto email(String email) {
    this.email = email;
    return this;
  }

  /**
   * Get email
   * @return email
  */
  @NotNull 
  @Schema(name = "email", required = true)
  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public RosterMembershipResponseDto member(Boolean member) {
    this.member = member;
    return this;
  }

  /**
   * Get member
   * @return member
  */
  @NotNull 
  @Schema(name = "member", required = true)
  public Boolean getMember() {
    return member;
  }

  public void setMember(Boolean member) {
    this.member = member;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    RosterMembershipResponseDto rosterMembershipResponse = (RosterMembershipResponseDto) o;
    return Objects.equals(this.courseCohortId, rosterMembershipResponse.courseCohortId) &&
        Objects.equals(this.organizationId, rosterMembershipResponse.organizationId) &&
        Objects.equals(this.email, rosterMembershipResponse.email) &&
        Objects.equals(this.member, rosterMembershipResponse.member);
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseCohortId, organizationId, email, member);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class RosterMembershipResponseDto {\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    organizationId: ").append(toIndentedString(organizationId)).append("\n");
    sb.append("    email: ").append(toIndentedString(email)).append("\n");
    sb.append("    member: ").append(toIndentedString(member)).append("\n");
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

