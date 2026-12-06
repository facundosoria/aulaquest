package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * CourseCohortGitInstallationStartResponseDto
 */

@JsonTypeName("CourseCohortGitInstallationStartResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseCohortGitInstallationStartResponseDto {

  @JsonProperty("flow_id")
  private UUID flowId;

  @JsonProperty("redirect_url")
  private String redirectUrl;

  @JsonProperty("expires_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime expiresAt;

  public CourseCohortGitInstallationStartResponseDto flowId(UUID flowId) {
    this.flowId = flowId;
    return this;
  }

  /**
   * Identifier of the single-use installation flow
   * @return flowId
  */
  @NotNull @Valid 
  @Schema(name = "flow_id", description = "Identifier of the single-use installation flow", required = true)
  public UUID getFlowId() {
    return flowId;
  }

  public void setFlowId(UUID flowId) {
    this.flowId = flowId;
  }

  public CourseCohortGitInstallationStartResponseDto redirectUrl(String redirectUrl) {
    this.redirectUrl = redirectUrl;
    return this;
  }

  /**
   * Provider URL the browser must open to install the GitHub App
   * @return redirectUrl
  */
  @NotNull 
  @Schema(name = "redirect_url", example = "https://github.com/apps/tpi-course/installations/new?state=...", description = "Provider URL the browser must open to install the GitHub App", required = true)
  public String getRedirectUrl() {
    return redirectUrl;
  }

  public void setRedirectUrl(String redirectUrl) {
    this.redirectUrl = redirectUrl;
  }

  public CourseCohortGitInstallationStartResponseDto expiresAt(OffsetDateTime expiresAt) {
    this.expiresAt = expiresAt;
    return this;
  }

  /**
   * Instant after which the single-use state is no longer accepted
   * @return expiresAt
  */
  @NotNull @Valid 
  @Schema(name = "expires_at", description = "Instant after which the single-use state is no longer accepted", required = true)
  public OffsetDateTime getExpiresAt() {
    return expiresAt;
  }

  public void setExpiresAt(OffsetDateTime expiresAt) {
    this.expiresAt = expiresAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseCohortGitInstallationStartResponseDto courseCohortGitInstallationStartResponse = (CourseCohortGitInstallationStartResponseDto) o;
    return Objects.equals(this.flowId, courseCohortGitInstallationStartResponse.flowId) &&
        Objects.equals(this.redirectUrl, courseCohortGitInstallationStartResponse.redirectUrl) &&
        Objects.equals(this.expiresAt, courseCohortGitInstallationStartResponse.expiresAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(flowId, redirectUrl, expiresAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseCohortGitInstallationStartResponseDto {\n");
    sb.append("    flowId: ").append(toIndentedString(flowId)).append("\n");
    sb.append("    redirectUrl: ").append(toIndentedString(redirectUrl)).append("\n");
    sb.append("    expiresAt: ").append(toIndentedString(expiresAt)).append("\n");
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

