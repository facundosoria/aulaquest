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
 * RepositoryPreviewRequestDto
 */

@JsonTypeName("RepositoryPreviewRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class RepositoryPreviewRequestDto {

  @JsonProperty("external_url")
  private String externalUrl;

  @JsonProperty("repository_token")
  private String repositoryToken;

  public RepositoryPreviewRequestDto externalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
    return this;
  }

  /**
   * https://github.com/{owner}/{repo}, optionally followed by /tree/{ref}.
   * @return externalUrl
  */
  @NotNull @Size(max = 2048) 
  @Schema(name = "external_url", description = "https://github.com/{owner}/{repo}, optionally followed by /tree/{ref}.", required = true)
  public String getExternalUrl() {
    return externalUrl;
  }

  public void setExternalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
  }

  public RepositoryPreviewRequestDto repositoryToken(String repositoryToken) {
    this.repositoryToken = repositoryToken;
    return this;
  }

  /**
   * Only for a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.
   * @return repositoryToken
  */
  @Size(max = 255) 
  @Schema(name = "repository_token", description = "Only for a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.", required = false)
  public String getRepositoryToken() {
    return repositoryToken;
  }

  public void setRepositoryToken(String repositoryToken) {
    this.repositoryToken = repositoryToken;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    RepositoryPreviewRequestDto repositoryPreviewRequest = (RepositoryPreviewRequestDto) o;
    return Objects.equals(this.externalUrl, repositoryPreviewRequest.externalUrl) &&
        Objects.equals(this.repositoryToken, repositoryPreviewRequest.repositoryToken);
  }

  @Override
  public int hashCode() {
    return Objects.hash(externalUrl, repositoryToken);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class RepositoryPreviewRequestDto {\n");
    sb.append("    externalUrl: ").append(toIndentedString(externalUrl)).append("\n");
    sb.append("    repositoryToken: ").append(toIndentedString(repositoryToken)).append("\n");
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

