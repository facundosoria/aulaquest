package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonValue;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * Only for GITHUB_REPO. The version of the repository that was published.
 */

@Schema(name = "CourseContentRepository", description = "Only for GITHUB_REPO. The version of the repository that was published.")
@JsonTypeName("CourseContentRepository")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseContentRepositoryDto {

  @JsonProperty("owner")
  private String owner;

  @JsonProperty("name")
  private String name;

  @JsonProperty("ref")
  private String ref;

  @JsonProperty("commit_sha")
  private String commitSha;

  @JsonProperty("description")
  private String description;

  @JsonProperty("tree_truncated")
  private Boolean treeTruncated;

  /**
   * PRIVATE when it was published with a token: its files were stored then, and its links to GitHub only open for people with access.
   */
  public enum VisibilityEnum {
    PUBLIC("PUBLIC"),
    
    PRIVATE("PRIVATE");

    private String value;

    VisibilityEnum(String value) {
      this.value = value;
    }

    @JsonValue
    public String getValue() {
      return value;
    }

    @Override
    public String toString() {
      return String.valueOf(value);
    }

    @JsonCreator
    public static VisibilityEnum fromValue(String value) {
      for (VisibilityEnum b : VisibilityEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("visibility")
  private VisibilityEnum visibility;

  public CourseContentRepositoryDto owner(String owner) {
    this.owner = owner;
    return this;
  }

  /**
   * Owner of the repository, as GitHub spells it.
   * @return owner
  */
  @NotNull 
  @Schema(name = "owner", description = "Owner of the repository, as GitHub spells it.", required = true)
  public String getOwner() {
    return owner;
  }

  public void setOwner(String owner) {
    this.owner = owner;
  }

  public CourseContentRepositoryDto name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Name of the repository, as GitHub spells it.
   * @return name
  */
  @NotNull 
  @Schema(name = "name", description = "Name of the repository, as GitHub spells it.", required = true)
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public CourseContentRepositoryDto ref(String ref) {
    this.ref = ref;
    return this;
  }

  /**
   * Branch, tag or commit the teacher chose, or the default branch.
   * @return ref
  */
  @NotNull 
  @Schema(name = "ref", description = "Branch, tag or commit the teacher chose, or the default branch.", required = true)
  public String getRef() {
    return ref;
  }

  public void setRef(String ref) {
    this.ref = ref;
  }

  public CourseContentRepositoryDto commitSha(String commitSha) {
    this.commitSha = commitSha;
    return this;
  }

  /**
   * Commit the ref pointed to when it was published.
   * @return commitSha
  */
  @NotNull 
  @Schema(name = "commit_sha", description = "Commit the ref pointed to when it was published.", required = true)
  public String getCommitSha() {
    return commitSha;
  }

  public void setCommitSha(String commitSha) {
    this.commitSha = commitSha;
  }

  public CourseContentRepositoryDto description(String description) {
    this.description = description;
    return this;
  }

  /**
   * Description of the repository on GitHub, if it has one.
   * @return description
  */
  
  @Schema(name = "description", description = "Description of the repository on GitHub, if it has one.", required = false)
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public CourseContentRepositoryDto treeTruncated(Boolean treeTruncated) {
    this.treeTruncated = treeTruncated;
    return this;
  }

  /**
   * True when the repository was too large and only part of its file tree was saved.
   * @return treeTruncated
  */
  @NotNull 
  @Schema(name = "tree_truncated", description = "True when the repository was too large and only part of its file tree was saved.", required = true)
  public Boolean getTreeTruncated() {
    return treeTruncated;
  }

  public void setTreeTruncated(Boolean treeTruncated) {
    this.treeTruncated = treeTruncated;
  }

  public CourseContentRepositoryDto visibility(VisibilityEnum visibility) {
    this.visibility = visibility;
    return this;
  }

  /**
   * PRIVATE when it was published with a token: its files were stored then, and its links to GitHub only open for people with access.
   * @return visibility
  */
  @NotNull 
  @Schema(name = "visibility", description = "PRIVATE when it was published with a token: its files were stored then, and its links to GitHub only open for people with access.", required = true)
  public VisibilityEnum getVisibility() {
    return visibility;
  }

  public void setVisibility(VisibilityEnum visibility) {
    this.visibility = visibility;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseContentRepositoryDto courseContentRepository = (CourseContentRepositoryDto) o;
    return Objects.equals(this.owner, courseContentRepository.owner) &&
        Objects.equals(this.name, courseContentRepository.name) &&
        Objects.equals(this.ref, courseContentRepository.ref) &&
        Objects.equals(this.commitSha, courseContentRepository.commitSha) &&
        Objects.equals(this.description, courseContentRepository.description) &&
        Objects.equals(this.treeTruncated, courseContentRepository.treeTruncated) &&
        Objects.equals(this.visibility, courseContentRepository.visibility);
  }

  @Override
  public int hashCode() {
    return Objects.hash(owner, name, ref, commitSha, description, treeTruncated, visibility);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseContentRepositoryDto {\n");
    sb.append("    owner: ").append(toIndentedString(owner)).append("\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    ref: ").append(toIndentedString(ref)).append("\n");
    sb.append("    commitSha: ").append(toIndentedString(commitSha)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    treeTruncated: ").append(toIndentedString(treeTruncated)).append("\n");
    sb.append("    visibility: ").append(toIndentedString(visibility)).append("\n");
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

