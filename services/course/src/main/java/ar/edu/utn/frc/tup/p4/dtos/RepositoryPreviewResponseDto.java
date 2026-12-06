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
 * RepositoryPreviewResponseDto
 */

@JsonTypeName("RepositoryPreviewResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class RepositoryPreviewResponseDto {

  @JsonProperty("repository")
  private CourseContentRepositoryDto repository;

  @JsonProperty("entries")
  @Valid
  private List<CourseContentRepositoryEntryDto> entries = new ArrayList<>();

  public RepositoryPreviewResponseDto repository(CourseContentRepositoryDto repository) {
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

  public RepositoryPreviewResponseDto entries(List<CourseContentRepositoryEntryDto> entries) {
    this.entries = entries;
    return this;
  }

  public RepositoryPreviewResponseDto addEntriesItem(CourseContentRepositoryEntryDto entriesItem) {
    this.entries.add(entriesItem);
    return this;
  }

  /**
   * Every file and folder of the commit, in path order, within the limits of a published repository (see repository.tree_truncated).
   * @return entries
  */
  @NotNull @Valid 
  @Schema(name = "entries", description = "Every file and folder of the commit, in path order, within the limits of a published repository (see repository.tree_truncated).", required = true)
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
    RepositoryPreviewResponseDto repositoryPreviewResponse = (RepositoryPreviewResponseDto) o;
    return Objects.equals(this.repository, repositoryPreviewResponse.repository) &&
        Objects.equals(this.entries, repositoryPreviewResponse.entries);
  }

  @Override
  public int hashCode() {
    return Objects.hash(repository, entries);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class RepositoryPreviewResponseDto {\n");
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

