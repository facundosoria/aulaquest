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
 * Position of focus_user_id. Only present when focus_user_id was sent.
 */

@Schema(name = "CohortParticipantFocus", description = "Position of focus_user_id. Only present when focus_user_id was sent.")
@JsonTypeName("CohortParticipantFocus")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortParticipantFocusDto {

  @JsonProperty("found")
  private Boolean found;

  @JsonProperty("page")
  private Integer page;

  @JsonProperty("index")
  private Integer index;

  public CohortParticipantFocusDto found(Boolean found) {
    this.found = found;
    return this;
  }

  /**
   * Whether the user is in the filtered set.
   * @return found
  */
  @NotNull 
  @Schema(name = "found", description = "Whether the user is in the filtered set.", required = true)
  public Boolean getFound() {
    return found;
  }

  public void setFound(Boolean found) {
    this.found = found;
  }

  public CohortParticipantFocusDto page(Integer page) {
    this.page = page;
    return this;
  }

  /**
   * Zero-based page containing the user; null when not found.
   * @return page
  */
  
  @Schema(name = "page", description = "Zero-based page containing the user; null when not found.", required = false)
  public Integer getPage() {
    return page;
  }

  public void setPage(Integer page) {
    this.page = page;
  }

  public CohortParticipantFocusDto index(Integer index) {
    this.index = index;
    return this;
  }

  /**
   * Zero-based position inside that page; null when not found.
   * @return index
  */
  
  @Schema(name = "index", description = "Zero-based position inside that page; null when not found.", required = false)
  public Integer getIndex() {
    return index;
  }

  public void setIndex(Integer index) {
    this.index = index;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortParticipantFocusDto cohortParticipantFocus = (CohortParticipantFocusDto) o;
    return Objects.equals(this.found, cohortParticipantFocus.found) &&
        Objects.equals(this.page, cohortParticipantFocus.page) &&
        Objects.equals(this.index, cohortParticipantFocus.index);
  }

  @Override
  public int hashCode() {
    return Objects.hash(found, page, index);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortParticipantFocusDto {\n");
    sb.append("    found: ").append(toIndentedString(found)).append("\n");
    sb.append("    page: ").append(toIndentedString(page)).append("\n");
    sb.append("    index: ").append(toIndentedString(index)).append("\n");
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

