package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * ReorderSectionsRequestDto
 */

@JsonTypeName("ReorderSectionsRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ReorderSectionsRequestDto {

  @JsonProperty("ordered_section_ids")
  @Valid
  private List<UUID> orderedSectionIds = new ArrayList<>();

  public ReorderSectionsRequestDto orderedSectionIds(List<UUID> orderedSectionIds) {
    this.orderedSectionIds = orderedSectionIds;
    return this;
  }

  public ReorderSectionsRequestDto addOrderedSectionIdsItem(UUID orderedSectionIdsItem) {
    this.orderedSectionIds.add(orderedSectionIdsItem);
    return this;
  }

  /**
   * The complete set of active section IDs of the cohort in the desired order.
   * @return orderedSectionIds
  */
  @NotNull @Valid @Size(min = 1) 
  @Schema(name = "ordered_section_ids", description = "The complete set of active section IDs of the cohort in the desired order.", required = true)
  public List<UUID> getOrderedSectionIds() {
    return orderedSectionIds;
  }

  public void setOrderedSectionIds(List<UUID> orderedSectionIds) {
    this.orderedSectionIds = orderedSectionIds;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ReorderSectionsRequestDto reorderSectionsRequest = (ReorderSectionsRequestDto) o;
    return Objects.equals(this.orderedSectionIds, reorderSectionsRequest.orderedSectionIds);
  }

  @Override
  public int hashCode() {
    return Objects.hash(orderedSectionIds);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ReorderSectionsRequestDto {\n");
    sb.append("    orderedSectionIds: ").append(toIndentedString(orderedSectionIds)).append("\n");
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

