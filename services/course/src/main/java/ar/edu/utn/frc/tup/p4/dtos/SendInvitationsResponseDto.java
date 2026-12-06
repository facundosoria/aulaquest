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
 * SendInvitationsResponseDto
 */

@JsonTypeName("SendInvitationsResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SendInvitationsResponseDto {

  @JsonProperty("invited")
  private Integer invited;

  public SendInvitationsResponseDto invited(Integer invited) {
    this.invited = invited;
    return this;
  }

  /**
   * Entries that were invited
   * @return invited
  */
  
  @Schema(name = "invited", description = "Entries that were invited", required = false)
  public Integer getInvited() {
    return invited;
  }

  public void setInvited(Integer invited) {
    this.invited = invited;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SendInvitationsResponseDto sendInvitationsResponse = (SendInvitationsResponseDto) o;
    return Objects.equals(this.invited, sendInvitationsResponse.invited);
  }

  @Override
  public int hashCode() {
    return Objects.hash(invited);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SendInvitationsResponseDto {\n");
    sb.append("    invited: ").append(toIndentedString(invited)).append("\n");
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

