package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CohortArchiveProblemAllOfDto
 */

@JsonTypeName("CohortArchiveProblem_allOf")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortArchiveProblemAllOfDto {

  @JsonProperty("pending_count")
  private Long pendingCount;

  @JsonProperty("oldest_pending_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime oldestPendingAt;

  public CohortArchiveProblemAllOfDto pendingCount(Long pendingCount) {
    this.pendingCount = pendingCount;
    return this;
  }

  /**
   * Evaluations still without a published grade in llm-service.
   * @return pendingCount
  */
  
  @Schema(name = "pending_count", description = "Evaluations still without a published grade in llm-service.", required = false)
  public Long getPendingCount() {
    return pendingCount;
  }

  public void setPendingCount(Long pendingCount) {
    this.pendingCount = pendingCount;
  }

  public CohortArchiveProblemAllOfDto oldestPendingAt(OffsetDateTime oldestPendingAt) {
    this.oldestPendingAt = oldestPendingAt;
    return this;
  }

  /**
   * Instant of the oldest pending evaluation, when llm-service reports one.
   * @return oldestPendingAt
  */
  @Valid 
  @Schema(name = "oldest_pending_at", description = "Instant of the oldest pending evaluation, when llm-service reports one.", required = false)
  public OffsetDateTime getOldestPendingAt() {
    return oldestPendingAt;
  }

  public void setOldestPendingAt(OffsetDateTime oldestPendingAt) {
    this.oldestPendingAt = oldestPendingAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortArchiveProblemAllOfDto cohortArchiveProblemAllOf = (CohortArchiveProblemAllOfDto) o;
    return Objects.equals(this.pendingCount, cohortArchiveProblemAllOf.pendingCount) &&
        Objects.equals(this.oldestPendingAt, cohortArchiveProblemAllOf.oldestPendingAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(pendingCount, oldestPendingAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortArchiveProblemAllOfDto {\n");
    sb.append("    pendingCount: ").append(toIndentedString(pendingCount)).append("\n");
    sb.append("    oldestPendingAt: ").append(toIndentedString(oldestPendingAt)).append("\n");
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

