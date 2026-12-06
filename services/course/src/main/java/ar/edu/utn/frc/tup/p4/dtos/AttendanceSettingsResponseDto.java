package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AbsenceThresholdTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertRuleDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceEntryModeDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStatusDto;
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
 * AttendanceSettingsResponseDto
 */

@JsonTypeName("AttendanceSettingsResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceSettingsResponseDto {

  @JsonProperty("qr_step_seconds")
  private Integer qrStepSeconds;

  @JsonProperty("alert_rules")
  @Valid
  private List<AttendanceAlertRuleDto> alertRules = new ArrayList<>();

  @JsonProperty("entry_mode")
  private AttendanceEntryModeDto entryMode;

  @JsonProperty("next_student_key")
  private String nextStudentKey;

  @JsonProperty("alert_high_visible")
  private Boolean alertHighVisible;

  @JsonProperty("alert_medium_visible")
  private Boolean alertMediumVisible;

  @JsonProperty("alert_low_visible")
  private Boolean alertLowVisible;

  @JsonProperty("absence_threshold_type")
  private AbsenceThresholdTypeDto absenceThresholdType;

  @JsonProperty("absence_threshold_count")
  private Integer absenceThresholdCount;

  @JsonProperty("absence_threshold_percent")
  private Integer absenceThresholdPercent;

  @JsonProperty("statuses")
  @Valid
  private List<AttendanceStatusDto> statuses = new ArrayList<>();

  public AttendanceSettingsResponseDto qrStepSeconds(Integer qrStepSeconds) {
    this.qrStepSeconds = qrStepSeconds;
    return this;
  }

  /**
   * Seconds each QR code lives before it rotates (3 to 5).
   * @return qrStepSeconds
  */
  @NotNull 
  @Schema(name = "qr_step_seconds", description = "Seconds each QR code lives before it rotates (3 to 5).", required = true)
  public Integer getQrStepSeconds() {
    return qrStepSeconds;
  }

  public void setQrStepSeconds(Integer qrStepSeconds) {
    this.qrStepSeconds = qrStepSeconds;
  }

  public AttendanceSettingsResponseDto alertRules(List<AttendanceAlertRuleDto> alertRules) {
    this.alertRules = alertRules;
    return this;
  }

  public AttendanceSettingsResponseDto addAlertRulesItem(AttendanceAlertRuleDto alertRulesItem) {
    this.alertRules.add(alertRulesItem);
    return this;
  }

  /**
   * Get alertRules
   * @return alertRules
  */
  @NotNull @Valid 
  @Schema(name = "alert_rules", required = true)
  public List<AttendanceAlertRuleDto> getAlertRules() {
    return alertRules;
  }

  public void setAlertRules(List<AttendanceAlertRuleDto> alertRules) {
    this.alertRules = alertRules;
  }

  public AttendanceSettingsResponseDto entryMode(AttendanceEntryModeDto entryMode) {
    this.entryMode = entryMode;
    return this;
  }

  /**
   * Get entryMode
   * @return entryMode
  */
  @NotNull @Valid 
  @Schema(name = "entry_mode", required = true)
  public AttendanceEntryModeDto getEntryMode() {
    return entryMode;
  }

  public void setEntryMode(AttendanceEntryModeDto entryMode) {
    this.entryMode = entryMode;
  }

  public AttendanceSettingsResponseDto nextStudentKey(String nextStudentKey) {
    this.nextStudentKey = nextStudentKey;
    return this;
  }

  /**
   * Get nextStudentKey
   * @return nextStudentKey
  */
  @NotNull 
  @Schema(name = "next_student_key", required = true)
  public String getNextStudentKey() {
    return nextStudentKey;
  }

  public void setNextStudentKey(String nextStudentKey) {
    this.nextStudentKey = nextStudentKey;
  }

  public AttendanceSettingsResponseDto alertHighVisible(Boolean alertHighVisible) {
    this.alertHighVisible = alertHighVisible;
    return this;
  }

  /**
   * Get alertHighVisible
   * @return alertHighVisible
  */
  @NotNull 
  @Schema(name = "alert_high_visible", required = true)
  public Boolean getAlertHighVisible() {
    return alertHighVisible;
  }

  public void setAlertHighVisible(Boolean alertHighVisible) {
    this.alertHighVisible = alertHighVisible;
  }

  public AttendanceSettingsResponseDto alertMediumVisible(Boolean alertMediumVisible) {
    this.alertMediumVisible = alertMediumVisible;
    return this;
  }

  /**
   * Get alertMediumVisible
   * @return alertMediumVisible
  */
  @NotNull 
  @Schema(name = "alert_medium_visible", required = true)
  public Boolean getAlertMediumVisible() {
    return alertMediumVisible;
  }

  public void setAlertMediumVisible(Boolean alertMediumVisible) {
    this.alertMediumVisible = alertMediumVisible;
  }

  public AttendanceSettingsResponseDto alertLowVisible(Boolean alertLowVisible) {
    this.alertLowVisible = alertLowVisible;
    return this;
  }

  /**
   * Get alertLowVisible
   * @return alertLowVisible
  */
  @NotNull 
  @Schema(name = "alert_low_visible", required = true)
  public Boolean getAlertLowVisible() {
    return alertLowVisible;
  }

  public void setAlertLowVisible(Boolean alertLowVisible) {
    this.alertLowVisible = alertLowVisible;
  }

  public AttendanceSettingsResponseDto absenceThresholdType(AbsenceThresholdTypeDto absenceThresholdType) {
    this.absenceThresholdType = absenceThresholdType;
    return this;
  }

  /**
   * Get absenceThresholdType
   * @return absenceThresholdType
  */
  @NotNull @Valid 
  @Schema(name = "absence_threshold_type", required = true)
  public AbsenceThresholdTypeDto getAbsenceThresholdType() {
    return absenceThresholdType;
  }

  public void setAbsenceThresholdType(AbsenceThresholdTypeDto absenceThresholdType) {
    this.absenceThresholdType = absenceThresholdType;
  }

  public AttendanceSettingsResponseDto absenceThresholdCount(Integer absenceThresholdCount) {
    this.absenceThresholdCount = absenceThresholdCount;
    return this;
  }

  /**
   * Get absenceThresholdCount
   * @return absenceThresholdCount
  */
  @NotNull 
  @Schema(name = "absence_threshold_count", required = true)
  public Integer getAbsenceThresholdCount() {
    return absenceThresholdCount;
  }

  public void setAbsenceThresholdCount(Integer absenceThresholdCount) {
    this.absenceThresholdCount = absenceThresholdCount;
  }

  public AttendanceSettingsResponseDto absenceThresholdPercent(Integer absenceThresholdPercent) {
    this.absenceThresholdPercent = absenceThresholdPercent;
    return this;
  }

  /**
   * Get absenceThresholdPercent
   * @return absenceThresholdPercent
  */
  @NotNull 
  @Schema(name = "absence_threshold_percent", required = true)
  public Integer getAbsenceThresholdPercent() {
    return absenceThresholdPercent;
  }

  public void setAbsenceThresholdPercent(Integer absenceThresholdPercent) {
    this.absenceThresholdPercent = absenceThresholdPercent;
  }

  public AttendanceSettingsResponseDto statuses(List<AttendanceStatusDto> statuses) {
    this.statuses = statuses;
    return this;
  }

  public AttendanceSettingsResponseDto addStatusesItem(AttendanceStatusDto statusesItem) {
    this.statuses.add(statusesItem);
    return this;
  }

  /**
   * Get statuses
   * @return statuses
  */
  @NotNull @Valid 
  @Schema(name = "statuses", required = true)
  public List<AttendanceStatusDto> getStatuses() {
    return statuses;
  }

  public void setStatuses(List<AttendanceStatusDto> statuses) {
    this.statuses = statuses;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceSettingsResponseDto attendanceSettingsResponse = (AttendanceSettingsResponseDto) o;
    return Objects.equals(this.qrStepSeconds, attendanceSettingsResponse.qrStepSeconds) &&
        Objects.equals(this.alertRules, attendanceSettingsResponse.alertRules) &&
        Objects.equals(this.entryMode, attendanceSettingsResponse.entryMode) &&
        Objects.equals(this.nextStudentKey, attendanceSettingsResponse.nextStudentKey) &&
        Objects.equals(this.alertHighVisible, attendanceSettingsResponse.alertHighVisible) &&
        Objects.equals(this.alertMediumVisible, attendanceSettingsResponse.alertMediumVisible) &&
        Objects.equals(this.alertLowVisible, attendanceSettingsResponse.alertLowVisible) &&
        Objects.equals(this.absenceThresholdType, attendanceSettingsResponse.absenceThresholdType) &&
        Objects.equals(this.absenceThresholdCount, attendanceSettingsResponse.absenceThresholdCount) &&
        Objects.equals(this.absenceThresholdPercent, attendanceSettingsResponse.absenceThresholdPercent) &&
        Objects.equals(this.statuses, attendanceSettingsResponse.statuses);
  }

  @Override
  public int hashCode() {
    return Objects.hash(qrStepSeconds, alertRules, entryMode, nextStudentKey, alertHighVisible, alertMediumVisible, alertLowVisible, absenceThresholdType, absenceThresholdCount, absenceThresholdPercent, statuses);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceSettingsResponseDto {\n");
    sb.append("    qrStepSeconds: ").append(toIndentedString(qrStepSeconds)).append("\n");
    sb.append("    alertRules: ").append(toIndentedString(alertRules)).append("\n");
    sb.append("    entryMode: ").append(toIndentedString(entryMode)).append("\n");
    sb.append("    nextStudentKey: ").append(toIndentedString(nextStudentKey)).append("\n");
    sb.append("    alertHighVisible: ").append(toIndentedString(alertHighVisible)).append("\n");
    sb.append("    alertMediumVisible: ").append(toIndentedString(alertMediumVisible)).append("\n");
    sb.append("    alertLowVisible: ").append(toIndentedString(alertLowVisible)).append("\n");
    sb.append("    absenceThresholdType: ").append(toIndentedString(absenceThresholdType)).append("\n");
    sb.append("    absenceThresholdCount: ").append(toIndentedString(absenceThresholdCount)).append("\n");
    sb.append("    absenceThresholdPercent: ").append(toIndentedString(absenceThresholdPercent)).append("\n");
    sb.append("    statuses: ").append(toIndentedString(statuses)).append("\n");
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

