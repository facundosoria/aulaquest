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
 * RefreshCourseContentRepositoryRequestDto
 */

@JsonTypeName("RefreshCourseContentRepositoryRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class RefreshCourseContentRepositoryRequestDto {

  @JsonProperty("repository_token")
  private String repositoryToken;

  public RefreshCourseContentRepositoryRequestDto repositoryToken(String repositoryToken) {
    this.repositoryToken = repositoryToken;
    return this;
  }

  /**
   * Required to refresh a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.
   * @return repositoryToken
  */
  @Size(max = 255) 
  @Schema(name = "repository_token", description = "Required to refresh a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.", required = false)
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
    RefreshCourseContentRepositoryRequestDto refreshCourseContentRepositoryRequest = (RefreshCourseContentRepositoryRequestDto) o;
    return Objects.equals(this.repositoryToken, refreshCourseContentRepositoryRequest.repositoryToken);
  }

  @Override
  public int hashCode() {
    return Objects.hash(repositoryToken);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class RefreshCourseContentRepositoryRequestDto {\n");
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

