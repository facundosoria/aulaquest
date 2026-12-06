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
 * ClaimAttendanceRequestDto
 */

@JsonTypeName("ClaimAttendanceRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ClaimAttendanceRequestDto {

  @JsonProperty("class_id")
  private UUID classId;

  @JsonProperty("token")
  private String token;

  public ClaimAttendanceRequestDto classId(UUID classId) {
    this.classId = classId;
    return this;
  }

  /**
   * Get classId
   * @return classId
  */
  @NotNull @Valid 
  @Schema(name = "class_id", required = true)
  public UUID getClassId() {
    return classId;
  }

  public void setClassId(UUID classId) {
    this.classId = classId;
  }

  public ClaimAttendanceRequestDto token(String token) {
    this.token = token;
    return this;
  }

  /**
   * Get token
   * @return token
  */
  @NotNull 
  @Schema(name = "token", required = true)
  public String getToken() {
    return token;
  }

  public void setToken(String token) {
    this.token = token;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ClaimAttendanceRequestDto claimAttendanceRequest = (ClaimAttendanceRequestDto) o;
    return Objects.equals(this.classId, claimAttendanceRequest.classId) &&
        Objects.equals(this.token, claimAttendanceRequest.token);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classId, token);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ClaimAttendanceRequestDto {\n");
    sb.append("    classId: ").append(toIndentedString(classId)).append("\n");
    sb.append("    token: ").append(toIndentedString(token)).append("\n");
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

