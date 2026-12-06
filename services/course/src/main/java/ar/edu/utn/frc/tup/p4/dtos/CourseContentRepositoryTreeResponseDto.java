package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryEntryDto;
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
 * CourseContentRepositoryTreeResponseDto
 */

@JsonTypeName("CourseContentRepositoryTreeResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseContentRepositoryTreeResponseDto {

  @JsonProperty("path")
  private String path;

  @JsonProperty("readme_path")
  private String readmePath;

  @JsonProperty("repository")
  private CourseContentRepositoryDto repository;

  @JsonProperty("entries")
  @Valid
  private List<CourseContentRepositoryEntryDto> entries = new ArrayList<>();

  public CourseContentRepositoryTreeResponseDto path(String path) {
    this.path = path;
    return this;
  }

  /**
   * Folder listed; empty for the root.
   * @return path
  */
  @NotNull 
  @Schema(name = "path", description = "Folder listed; empty for the root.", required = true)
  public String getPath() {
    return path;
  }

  public void setPath(String path) {
    this.path = path;
  }

  public CourseContentRepositoryTreeResponseDto readmePath(String readmePath) {
    this.readmePath = readmePath;
    return this;
  }

  /**
   * README of this folder, if it has one.
   * @return readmePath
  */
  
  @Schema(name = "readme_path", description = "README of this folder, if it has one.", required = false)
  public String getReadmePath() {
    return readmePath;
  }

  public void setReadmePath(String readmePath) {
    this.readmePath = readmePath;
  }

  public CourseContentRepositoryTreeResponseDto repository(CourseContentRepositoryDto repository) {
    this.repository = repository;
    return this;
  }

  /**
   * Get repository
   * @return repository
  */
  @NotNull @Valid 
  @Schema(name = "repository", required = true)
  public CourseContentRepositoryDto getRepository() {
    return repository;
  }

  public void setRepository(CourseContentRepositoryDto repository) {
    this.repository = repository;
  }

  public CourseContentRepositoryTreeResponseDto entries(List<CourseContentRepositoryEntryDto> entries) {
    this.entries = entries;
    return this;
  }

  public CourseContentRepositoryTreeResponseDto addEntriesItem(CourseContentRepositoryEntryDto entriesItem) {
    this.entries.add(entriesItem);
    return this;
  }

  /**
   * Get entries
   * @return entries
  */
  @NotNull @Valid 
  @Schema(name = "entries", required = true)
  public List<CourseContentRepositoryEntryDto> getEntries() {
    return entries;
  }

  public void setEntries(List<CourseContentRepositoryEntryDto> entries) {
    this.entries = entries;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseContentRepositoryTreeResponseDto courseContentRepositoryTreeResponse = (CourseContentRepositoryTreeResponseDto) o;
    return Objects.equals(this.path, courseContentRepositoryTreeResponse.path) &&
        Objects.equals(this.readmePath, courseContentRepositoryTreeResponse.readmePath) &&
        Objects.equals(this.repository, courseContentRepositoryTreeResponse.repository) &&
        Objects.equals(this.entries, courseContentRepositoryTreeResponse.entries);
  }

  @Override
  public int hashCode() {
    return Objects.hash(path, readmePath, repository, entries);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseContentRepositoryTreeResponseDto {\n");
    sb.append("    path: ").append(toIndentedString(path)).append("\n");
    sb.append("    readmePath: ").append(toIndentedString(readmePath)).append("\n");
    sb.append("    repository: ").append(toIndentedString(repository)).append("\n");
    sb.append("    entries: ").append(toIndentedString(entries)).append("\n");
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

