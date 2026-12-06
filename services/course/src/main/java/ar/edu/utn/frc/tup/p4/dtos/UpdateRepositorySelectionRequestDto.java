package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * UpdateRepositorySelectionRequestDto
 */

@JsonTypeName("UpdateRepositorySelectionRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateRepositorySelectionRequestDto {

  @JsonProperty("include_paths")
  @Valid
  private List<String> includePaths = null;

  @JsonProperty("exclude_paths")
  @Valid
  private List<String> excludePaths = null;

  @JsonProperty("repository_token")
  private String repositoryToken;

  public UpdateRepositorySelectionRequestDto includePaths(List<String> includePaths) {
    this.includePaths = includePaths;
    return this;
  }

  public UpdateRepositorySelectionRequestDto addIncludePathsItem(String includePathsItem) {
    if (this.includePaths == null) {
      this.includePaths = new ArrayList<>();
    }
    this.includePaths.add(includePathsItem);
    return this;
  }

  /**
   * Files or folders to publish, from the root of the repository; empty or absent publishes the whole repository.
   * @return includePaths
  */
  @Size(max = 500) 
  @Schema(name = "include_paths", description = "Files or folders to publish, from the root of the repository; empty or absent publishes the whole repository.", required = false)
  public List<String> getIncludePaths() {
    return includePaths;
  }

  public void setIncludePaths(List<String> includePaths) {
    this.includePaths = includePaths;
  }

  public UpdateRepositorySelectionRequestDto excludePaths(List<String> excludePaths) {
    this.excludePaths = excludePaths;
    return this;
  }

  public UpdateRepositorySelectionRequestDto addExcludePathsItem(String excludePathsItem) {
    if (this.excludePaths == null) {
      this.excludePaths = new ArrayList<>();
    }
    this.excludePaths.add(excludePathsItem);
    return this;
  }

  /**
   * Files or folders left out, even inside an included folder.
   * @return excludePaths
  */
  @Size(max = 500) 
  @Schema(name = "exclude_paths", description = "Files or folders left out, even inside an included folder.", required = false)
  public List<String> getExcludePaths() {
    return excludePaths;
  }

  public void setExcludePaths(List<String> excludePaths) {
    this.excludePaths = excludePaths;
  }

  public UpdateRepositorySelectionRequestDto repositoryToken(String repositoryToken) {
    this.repositoryToken = repositoryToken;
    return this;
  }

  /**
   * Required for a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.
   * @return repositoryToken
  */
  @Size(max = 255) 
  @Schema(name = "repository_token", description = "Required for a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.", required = false)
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
    UpdateRepositorySelectionRequestDto updateRepositorySelectionRequest = (UpdateRepositorySelectionRequestDto) o;
    return Objects.equals(this.includePaths, updateRepositorySelectionRequest.includePaths) &&
        Objects.equals(this.excludePaths, updateRepositorySelectionRequest.excludePaths) &&
        Objects.equals(this.repositoryToken, updateRepositorySelectionRequest.repositoryToken);
  }

  @Override
  public int hashCode() {
    return Objects.hash(includePaths, excludePaths, repositoryToken);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateRepositorySelectionRequestDto {\n");
    sb.append("    includePaths: ").append(toIndentedString(includePaths)).append("\n");
    sb.append("    excludePaths: ").append(toIndentedString(excludePaths)).append("\n");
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

