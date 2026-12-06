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
 * CourseCohortGitConfigResponseDto
 */

@JsonTypeName("CourseCohortGitConfigResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseCohortGitConfigResponseDto {

  @JsonProperty("provider")
  private String provider;

  @JsonProperty("organization")
  private String organization;

  @JsonProperty("configured")
  private Boolean configured;

  @JsonProperty("enabled")
  private Boolean enabled;

  @JsonProperty("api_base_url")
  private String apiBaseUrl;

  public CourseCohortGitConfigResponseDto provider(String provider) {
    this.provider = provider;
    return this;
  }

  /**
   * Git provider (e.g. GITHUB)
   * @return provider
  */
  @NotNull 
  @Schema(name = "provider", example = "GITHUB", description = "Git provider (e.g. GITHUB)", required = true)
  public String getProvider() {
    return provider;
  }

  public void setProvider(String provider) {
    this.provider = provider;
  }

  public CourseCohortGitConfigResponseDto organization(String organization) {
    this.organization = organization;
    return this;
  }

  /**
   * Git organization name associated with this cohort
   * @return organization
  */
  
  @Schema(name = "organization", example = "tpi-cohort-2026-1", description = "Git organization name associated with this cohort", required = false)
  public String getOrganization() {
    return organization;
  }

  public void setOrganization(String organization) {
    this.organization = organization;
  }

  public CourseCohortGitConfigResponseDto configured(Boolean configured) {
    this.configured = configured;
    return this;
  }

  /**
   * True when an active organization is configured for the cohort
   * @return configured
  */
  @NotNull 
  @Schema(name = "configured", example = "true", description = "True when an active organization is configured for the cohort", required = true)
  public Boolean getConfigured() {
    return configured;
  }

  public void setConfigured(Boolean configured) {
    this.configured = configured;
  }

  public CourseCohortGitConfigResponseDto enabled(Boolean enabled) {
    this.enabled = enabled;
    return this;
  }

  /**
   * True when the integration is active and enabled for practical challenges
   * @return enabled
  */
  @NotNull 
  @Schema(name = "enabled", example = "true", description = "True when the integration is active and enabled for practical challenges", required = true)
  public Boolean getEnabled() {
    return enabled;
  }

  public void setEnabled(Boolean enabled) {
    this.enabled = enabled;
  }

  public CourseCohortGitConfigResponseDto apiBaseUrl(String apiBaseUrl) {
    this.apiBaseUrl = apiBaseUrl;
    return this;
  }

  /**
   * API base URL for the Git provider
   * @return apiBaseUrl
  */
  @NotNull 
  @Schema(name = "api_base_url", example = "https://api.github.com", description = "API base URL for the Git provider", required = true)
  public String getApiBaseUrl() {
    return apiBaseUrl;
  }

  public void setApiBaseUrl(String apiBaseUrl) {
    this.apiBaseUrl = apiBaseUrl;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseCohortGitConfigResponseDto courseCohortGitConfigResponse = (CourseCohortGitConfigResponseDto) o;
    return Objects.equals(this.provider, courseCohortGitConfigResponse.provider) &&
        Objects.equals(this.organization, courseCohortGitConfigResponse.organization) &&
        Objects.equals(this.configured, courseCohortGitConfigResponse.configured) &&
        Objects.equals(this.enabled, courseCohortGitConfigResponse.enabled) &&
        Objects.equals(this.apiBaseUrl, courseCohortGitConfigResponse.apiBaseUrl);
  }

  @Override
  public int hashCode() {
    return Objects.hash(provider, organization, configured, enabled, apiBaseUrl);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseCohortGitConfigResponseDto {\n");
    sb.append("    provider: ").append(toIndentedString(provider)).append("\n");
    sb.append("    organization: ").append(toIndentedString(organization)).append("\n");
    sb.append("    configured: ").append(toIndentedString(configured)).append("\n");
    sb.append("    enabled: ").append(toIndentedString(enabled)).append("\n");
    sb.append("    apiBaseUrl: ").append(toIndentedString(apiBaseUrl)).append("\n");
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

