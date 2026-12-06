package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * SetInvitationCodeRequestDto
 */

@JsonTypeName("SetInvitationCodeRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SetInvitationCodeRequestDto {

  @JsonProperty("invitation_code")
  private String invitationCode;

  public SetInvitationCodeRequestDto invitationCode(String invitationCode) {
    this.invitationCode = invitationCode;
    return this;
  }

  /**
   * 1 to 20 letters, digits, '-' or '_'. Surrounding spaces are not counted: the code is stored trimmed and in upper case. 
   * @return invitationCode
  */
  @NotNull @Pattern(regexp = "^\\s*[A-Za-z0-9_-]{1,20}\\s*$") 
  @Schema(name = "invitation_code", example = "PIV-2026", description = "1 to 20 letters, digits, '-' or '_'. Surrounding spaces are not counted: the code is stored trimmed and in upper case. ", required = true)
  public String getInvitationCode() {
    return invitationCode;
  }

  public void setInvitationCode(String invitationCode) {
    this.invitationCode = invitationCode;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SetInvitationCodeRequestDto setInvitationCodeRequest = (SetInvitationCodeRequestDto) o;
    return Objects.equals(this.invitationCode, setInvitationCodeRequest.invitationCode);
  }

  @Override
  public int hashCode() {
    return Objects.hash(invitationCode);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SetInvitationCodeRequestDto {\n");
    sb.append("    invitationCode: ").append(toIndentedString(invitationCode)).append("\n");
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

