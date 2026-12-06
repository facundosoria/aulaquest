package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.FinalAcademicStatusItemDto;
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
 * FinalAcademicStatusBatchRequestDto
 */

@JsonTypeName("FinalAcademicStatusBatchRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class FinalAcademicStatusBatchRequestDto {

  @JsonProperty("items")
  @Valid
  private List<FinalAcademicStatusItemDto> items = new ArrayList<>();

  public FinalAcademicStatusBatchRequestDto items(List<FinalAcademicStatusItemDto> items) {
    this.items = items;
    return this;
  }

  public FinalAcademicStatusBatchRequestDto addItemsItem(FinalAcademicStatusItemDto itemsItem) {
    this.items.add(itemsItem);
    return this;
  }

  /**
   * Final academic statuses to set, at most one per enrollment
   * @return items
  */
  @NotNull @Valid @Size(min = 1) 
  @Schema(name = "items", description = "Final academic statuses to set, at most one per enrollment", required = true)
  public List<FinalAcademicStatusItemDto> getItems() {
    return items;
  }

  public void setItems(List<FinalAcademicStatusItemDto> items) {
    this.items = items;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    FinalAcademicStatusBatchRequestDto finalAcademicStatusBatchRequest = (FinalAcademicStatusBatchRequestDto) o;
    return Objects.equals(this.items, finalAcademicStatusBatchRequest.items);
  }

  @Override
  public int hashCode() {
    return Objects.hash(items);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class FinalAcademicStatusBatchRequestDto {\n");
    sb.append("    items: ").append(toIndentedString(items)).append("\n");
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

