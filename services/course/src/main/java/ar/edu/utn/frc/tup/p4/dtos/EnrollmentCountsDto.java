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
 * EnrollmentCountsDto
 */

@JsonTypeName("EnrollmentCounts")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class EnrollmentCountsDto {

  @JsonProperty("total")
  private Integer total;

  @JsonProperty("by_status")
  @Valid
  private Map<String, Integer> byStatus = new HashMap<>();

  @JsonProperty("withdrawn")
  private Integer withdrawn;

  public EnrollmentCountsDto total(Integer total) {
    this.total = total;
    return this;
  }

  /**
   * Active enrollments, the sum of by_status
   * @return total
  */
  @NotNull 
  @Schema(name = "total", description = "Active enrollments, the sum of by_status", required = true)
  public Integer getTotal() {
    return total;
  }

  public void setTotal(Integer total) {
    this.total = total;
  }

  public EnrollmentCountsDto byStatus(Map<String, Integer> byStatus) {
    this.byStatus = byStatus;
    return this;
  }

  public EnrollmentCountsDto putByStatusItem(String key, Integer byStatusItem) {
    this.byStatus.put(key, byStatusItem);
    return this;
  }

  /**
   * Active enrollments per status (PENDING, VALIDATED, REJECTED), zero when none; each value equals the total_elements of GET /course-cohorts/{id}/enrollments?status= 
   * @return byStatus
  */
  @NotNull 
  @Schema(name = "by_status", description = "Active enrollments per status (PENDING, VALIDATED, REJECTED), zero when none; each value equals the total_elements of GET /course-cohorts/{id}/enrollments?status= ", required = true)
  public Map<String, Integer> getByStatus() {
    return byStatus;
  }

  public void setByStatus(Map<String, Integer> byStatus) {
    this.byStatus = byStatus;
  }

  public EnrollmentCountsDto withdrawn(Integer withdrawn) {
    this.withdrawn = withdrawn;
    return this;
  }

  /**
   * Enrollments that ended in a withdrawal, not part of total
   * @return withdrawn
  */
  @NotNull 
  @Schema(name = "withdrawn", description = "Enrollments that ended in a withdrawal, not part of total", required = true)
  public Integer getWithdrawn() {
    return withdrawn;
  }

  public void setWithdrawn(Integer withdrawn) {
    this.withdrawn = withdrawn;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    EnrollmentCountsDto enrollmentCounts = (EnrollmentCountsDto) o;
    return Objects.equals(this.total, enrollmentCounts.total) &&
        Objects.equals(this.byStatus, enrollmentCounts.byStatus) &&
        Objects.equals(this.withdrawn, enrollmentCounts.withdrawn);
  }

  @Override
  public int hashCode() {
    return Objects.hash(total, byStatus, withdrawn);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class EnrollmentCountsDto {\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
    sb.append("    byStatus: ").append(toIndentedString(byStatus)).append("\n");
    sb.append("    withdrawn: ").append(toIndentedString(withdrawn)).append("\n");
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

