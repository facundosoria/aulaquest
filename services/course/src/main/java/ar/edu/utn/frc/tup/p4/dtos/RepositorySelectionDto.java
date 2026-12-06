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
 * RepositorySelectionDto
 */

@JsonTypeName("RepositorySelection")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class RepositorySelectionDto {

  @JsonProperty("include_paths")
  @Valid
  private List<String> includePaths = new ArrayList<>();

  @JsonProperty("exclude_paths")
  @Valid
  private List<String> excludePaths = new ArrayList<>();

  public RepositorySelectionDto includePaths(List<String> includePaths) {
    this.includePaths = includePaths;
    return this;
  }

  public RepositorySelectionDto addIncludePathsItem(String includePathsItem) {
    this.includePaths.add(includePathsItem);
    return this;
  }

  /**
   * Files or folders published; empty for the whole repository.
   * @return includePaths
  */
  @NotNull 
  @Schema(name = "include_paths", description = "Files or folders published; empty for the whole repository.", required = true)
  public List<String> getIncludePaths() {
    return includePaths;
  }

  public void setIncludePaths(List<String> includePaths) {
    this.includePaths = includePaths;
  }

  public RepositorySelectionDto excludePaths(List<String> excludePaths) {
    this.excludePaths = excludePaths;
    return this;
  }

  public RepositorySelectionDto addExcludePathsItem(String excludePathsItem) {
    this.excludePaths.add(excludePathsItem);
    return this;
  }

  /**
   * Files or folders left out, even inside an included folder.
   * @return excludePaths
  */
  @NotNull 
  @Schema(name = "exclude_paths", description = "Files or folders left out, even inside an included folder.", required = true)
  public List<String> getExcludePaths() {
    return excludePaths;
  }

  public void setExcludePaths(List<String> excludePaths) {
    this.excludePaths = excludePaths;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    RepositorySelectionDto repositorySelection = (RepositorySelectionDto) o;
    return Objects.equals(this.includePaths, repositorySelection.includePaths) &&
        Objects.equals(this.excludePaths, repositorySelection.excludePaths);
  }

  @Override
  public int hashCode() {
    return Objects.hash(includePaths, excludePaths);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class RepositorySelectionDto {\n");
    sb.append("    includePaths: ").append(toIndentedString(includePaths)).append("\n");
    sb.append("    excludePaths: ").append(toIndentedString(excludePaths)).append("\n");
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

