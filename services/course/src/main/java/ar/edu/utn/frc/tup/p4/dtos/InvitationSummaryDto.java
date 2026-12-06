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
 * InvitationSummaryDto
 */

@JsonTypeName("InvitationSummary")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class InvitationSummaryDto {

  @JsonProperty("total")
  private Integer total;

  @JsonProperty("counts")
  @Valid
  private Map<String, Integer> counts = null;

  @JsonProperty("expired_count")
  private Integer expiredCount;

  @JsonProperty("registration_alert_days")
  private Integer registrationAlertDays;

  @JsonProperty("unfinished_after_alert_days")
  private Integer unfinishedAfterAlertDays;

  public InvitationSummaryDto total(Integer total) {
    this.total = total;
    return this;
  }

  /**
   * Active entries of the roster
   * @return total
  */
  
  @Schema(name = "total", description = "Active entries of the roster", required = false)
  public Integer getTotal() {
    return total;
  }

  public void setTotal(Integer total) {
    this.total = total;
  }

  public InvitationSummaryDto counts(Map<String, Integer> counts) {
    this.counts = counts;
    return this;
  }

  public InvitationSummaryDto putCountsItem(String key, Integer countsItem) {
    if (this.counts == null) {
      this.counts = new HashMap<>();
    }
    this.counts.put(key, countsItem);
    return this;
  }

  /**
   * Entries per invitation status, including PENDING_SEND
   * @return counts
  */
  
  @Schema(name = "counts", description = "Entries per invitation status, including PENDING_SEND", required = false)
  public Map<String, Integer> getCounts() {
    return counts;
  }

  public void setCounts(Map<String, Integer> counts) {
    this.counts = counts;
  }

  public InvitationSummaryDto expiredCount(Integer expiredCount) {
    this.expiredCount = expiredCount;
    return this;
  }

  /**
   * Entries whose link expired and who did not enroll
   * @return expiredCount
  */
  
  @Schema(name = "expired_count", description = "Entries whose link expired and who did not enroll", required = false)
  public Integer getExpiredCount() {
    return expiredCount;
  }

  public void setExpiredCount(Integer expiredCount) {
    this.expiredCount = expiredCount;
  }

  public InvitationSummaryDto registrationAlertDays(Integer registrationAlertDays) {
    this.registrationAlertDays = registrationAlertDays;
    return this;
  }

  /**
   * Days the cohort waits before alerting the professor
   * @return registrationAlertDays
  */
  
  @Schema(name = "registration_alert_days", description = "Days the cohort waits before alerting the professor", required = false)
  public Integer getRegistrationAlertDays() {
    return registrationAlertDays;
  }

  public void setRegistrationAlertDays(Integer registrationAlertDays) {
    this.registrationAlertDays = registrationAlertDays;
  }

  public InvitationSummaryDto unfinishedAfterAlertDays(Integer unfinishedAfterAlertDays) {
    this.unfinishedAfterAlertDays = unfinishedAfterAlertDays;
    return this;
  }

  /**
   * Students who did not finish after those days
   * @return unfinishedAfterAlertDays
  */
  
  @Schema(name = "unfinished_after_alert_days", description = "Students who did not finish after those days", required = false)
  public Integer getUnfinishedAfterAlertDays() {
    return unfinishedAfterAlertDays;
  }

  public void setUnfinishedAfterAlertDays(Integer unfinishedAfterAlertDays) {
    this.unfinishedAfterAlertDays = unfinishedAfterAlertDays;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    InvitationSummaryDto invitationSummary = (InvitationSummaryDto) o;
    return Objects.equals(this.total, invitationSummary.total) &&
        Objects.equals(this.counts, invitationSummary.counts) &&
        Objects.equals(this.expiredCount, invitationSummary.expiredCount) &&
        Objects.equals(this.registrationAlertDays, invitationSummary.registrationAlertDays) &&
        Objects.equals(this.unfinishedAfterAlertDays, invitationSummary.unfinishedAfterAlertDays);
  }

  @Override
  public int hashCode() {
    return Objects.hash(total, counts, expiredCount, registrationAlertDays, unfinishedAfterAlertDays);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class InvitationSummaryDto {\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
    sb.append("    counts: ").append(toIndentedString(counts)).append("\n");
    sb.append("    expiredCount: ").append(toIndentedString(expiredCount)).append("\n");
    sb.append("    registrationAlertDays: ").append(toIndentedString(registrationAlertDays)).append("\n");
    sb.append("    unfinishedAfterAlertDays: ").append(toIndentedString(unfinishedAfterAlertDays)).append("\n");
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

