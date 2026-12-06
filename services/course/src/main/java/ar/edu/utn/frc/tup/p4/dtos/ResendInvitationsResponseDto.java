package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.RejectedInvitationDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * ResendInvitationsResponseDto
 */

@JsonTypeName("ResendInvitationsResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ResendInvitationsResponseDto {

  @JsonProperty("resent")
  private Integer resent;

  @JsonProperty("rejected")
  @Valid
  private List<RejectedInvitationDto> rejected = null;

  public ResendInvitationsResponseDto resent(Integer resent) {
    this.resent = resent;
    return this;
  }

  /**
   * Get resent
   * @return resent
  */
  
  @Schema(name = "resent", required = false)
  public Integer getResent() {
    return resent;
  }

  public void setResent(Integer resent) {
    this.resent = resent;
  }

  public ResendInvitationsResponseDto rejected(List<RejectedInvitationDto> rejected) {
    this.rejected = rejected;
    return this;
  }

  public ResendInvitationsResponseDto addRejectedItem(RejectedInvitationDto rejectedItem) {
    if (this.rejected == null) {
      this.rejected = new ArrayList<>();
    }
    this.rejected.add(rejectedItem);
    return this;
  }

  /**
   * Get rejected
   * @return rejected
  */
  @Valid 
  @Schema(name = "rejected", required = false)
  public List<RejectedInvitationDto> getRejected() {
    return rejected;
  }

  public void setRejected(List<RejectedInvitationDto> rejected) {
    this.rejected = rejected;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ResendInvitationsResponseDto resendInvitationsResponse = (ResendInvitationsResponseDto) o;
    return Objects.equals(this.resent, resendInvitationsResponse.resent) &&
        Objects.equals(this.rejected, resendInvitationsResponse.rejected);
  }

  @Override
  public int hashCode() {
    return Objects.hash(resent, rejected);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ResendInvitationsResponseDto {\n");
    sb.append("    resent: ").append(toIndentedString(resent)).append("\n");
    sb.append("    rejected: ").append(toIndentedString(rejected)).append("\n");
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

