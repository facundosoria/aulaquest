package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.HashMap;
import java.util.Map;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CohortCountsDto
 */

@JsonTypeName("CohortCounts")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortCountsDto {

  @JsonProperty("total")
  private Integer total;

  @JsonProperty("by_status")
  @Valid
  private Map<String, Integer> byStatus = new HashMap<>();

  public CohortCountsDto total(Integer total) {
    this.total = total;
    return this;
  }

  /**
   * Non-deleted cohorts
   * @return total
  */
  @NotNull 
  @Schema(name = "total", description = "Non-deleted cohorts", required = true)
  public Integer getTotal() {
    return total;
  }

  public void setTotal(Integer total) {
    this.total = total;
  }

  public CohortCountsDto byStatus(Map<String, Integer> byStatus) {
    this.byStatus = byStatus;
    return this;
  }

  public CohortCountsDto putByStatusItem(String key, Integer byStatusItem) {
    this.byStatus.put(key, byStatusItem);
    return this;
  }

  /**
   * Non-deleted cohorts per lifecycle status, zero when none
   * @return byStatus
  */
  @NotNull 
  @Schema(name = "by_status", description = "Non-deleted cohorts per lifecycle status, zero when none", required = true)
  public Map<String, Integer> getByStatus() {
    return byStatus;
  }

  public void setByStatus(Map<String, Integer> byStatus) {
    this.byStatus = byStatus;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortCountsDto cohortCounts = (CohortCountsDto) o;
    return Objects.equals(this.total, cohortCounts.total) &&
        Objects.equals(this.byStatus, cohortCounts.byStatus);
  }

  @Override
  public int hashCode() {
    return Objects.hash(total, byStatus);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortCountsDto {\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
    sb.append("    byStatus: ").append(toIndentedString(byStatus)).append("\n");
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

