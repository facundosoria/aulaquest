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
 * AttendanceQrTokenDto
 */

@JsonTypeName("AttendanceQrToken")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceQrTokenDto {

  @JsonProperty("token")
  private String token;

  @JsonProperty("expires_in_seconds")
  private Integer expiresInSeconds;

  public AttendanceQrTokenDto token(String token) {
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

  public AttendanceQrTokenDto expiresInSeconds(Integer expiresInSeconds) {
    this.expiresInSeconds = expiresInSeconds;
    return this;
  }

  /**
   * Get expiresInSeconds
   * @return expiresInSeconds
  */
  @NotNull 
  @Schema(name = "expires_in_seconds", required = true)
  public Integer getExpiresInSeconds() {
    return expiresInSeconds;
  }

  public void setExpiresInSeconds(Integer expiresInSeconds) {
    this.expiresInSeconds = expiresInSeconds;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceQrTokenDto attendanceQrToken = (AttendanceQrTokenDto) o;
    return Objects.equals(this.token, attendanceQrToken.token) &&
        Objects.equals(this.expiresInSeconds, attendanceQrToken.expiresInSeconds);
  }

  @Override
  public int hashCode() {
    return Objects.hash(token, expiresInSeconds);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceQrTokenDto {\n");
    sb.append("    token: ").append(toIndentedString(token)).append("\n");
    sb.append("    expiresInSeconds: ").append(toIndentedString(expiresInSeconds)).append("\n");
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

