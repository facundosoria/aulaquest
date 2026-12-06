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
 * Always null for now: Courses does not record the last connection of the students yet 
 */

@Schema(name = "CohortSummary_last_connection_buckets", description = "Always null for now: Courses does not record the last connection of the students yet ")
@JsonTypeName("CohortSummary_last_connection_buckets")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortSummaryLastConnectionBucketsDto {

  @JsonProperty("last_24h")
  private Integer last24h;

  @JsonProperty("last_7d")
  private Integer last7d;

  @JsonProperty("older")
  private Integer older;

  public CohortSummaryLastConnectionBucketsDto last24h(Integer last24h) {
    this.last24h = last24h;
    return this;
  }

  /**
   * Students whose last connection was in the last 24 hours
   * @return last24h
  */
  @NotNull 
  @Schema(name = "last_24h", description = "Students whose last connection was in the last 24 hours", required = true)
  public Integer getLast24h() {
    return last24h;
  }

  public void setLast24h(Integer last24h) {
    this.last24h = last24h;
  }

  public CohortSummaryLastConnectionBucketsDto last7d(Integer last7d) {
    this.last7d = last7d;
    return this;
  }

  /**
   * Students whose last connection was between 24 hours and 7 days ago
   * @return last7d
  */
  @NotNull 
  @Schema(name = "last_7d", description = "Students whose last connection was between 24 hours and 7 days ago", required = true)
  public Integer getLast7d() {
    return last7d;
  }

  public void setLast7d(Integer last7d) {
    this.last7d = last7d;
  }

  public CohortSummaryLastConnectionBucketsDto older(Integer older) {
    this.older = older;
    return this;
  }

  /**
   * Students whose last connection was more than 7 days ago
   * @return older
  */
  @NotNull 
  @Schema(name = "older", description = "Students whose last connection was more than 7 days ago", required = true)
  public Integer getOlder() {
    return older;
  }

  public void setOlder(Integer older) {
    this.older = older;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortSummaryLastConnectionBucketsDto cohortSummaryLastConnectionBuckets = (CohortSummaryLastConnectionBucketsDto) o;
    return Objects.equals(this.last24h, cohortSummaryLastConnectionBuckets.last24h) &&
        Objects.equals(this.last7d, cohortSummaryLastConnectionBuckets.last7d) &&
        Objects.equals(this.older, cohortSummaryLastConnectionBuckets.older);
  }

  @Override
  public int hashCode() {
    return Objects.hash(last24h, last7d, older);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortSummaryLastConnectionBucketsDto {\n");
    sb.append("    last24h: ").append(toIndentedString(last24h)).append("\n");
    sb.append("    last7d: ").append(toIndentedString(last7d)).append("\n");
    sb.append("    older: ").append(toIndentedString(older)).append("\n");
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

