package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AbsenceThresholdTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertRuleDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceEntryModeDto;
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
 * UpdateAttendanceSettingsRequestDto
 */

@JsonTypeName("UpdateAttendanceSettingsRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateAttendanceSettingsRequestDto {

  @JsonProperty("qr_step_seconds")
  private Integer qrStepSeconds;

  @JsonProperty("alert_rules")
  @Valid
  private List<AttendanceAlertRuleDto> alertRules = null;

  @JsonProperty("entry_mode")
  private AttendanceEntryModeDto entryMode;

  @JsonProperty("next_student_key")
  private String nextStudentKey;

  @JsonProperty("absence_threshold_type")
  private AbsenceThresholdTypeDto absenceThresholdType;

  @JsonProperty("absence_threshold_count")
  private Integer absenceThresholdCount;

  @JsonProperty("absence_threshold_percent")
  private Integer absenceThresholdPercent;

  public UpdateAttendanceSettingsRequestDto qrStepSeconds(Integer qrStepSeconds) {
    this.qrStepSeconds = qrStepSeconds;
    return this;
  }

  /**
   * Seconds each QR code lives (3 to 5). Absent keeps the current value.
   * @return qrStepSeconds
  */
  
  @Schema(name = "qr_step_seconds", description = "Seconds each QR code lives (3 to 5). Absent keeps the current value.", required = false)
  public Integer getQrStepSeconds() {
    return qrStepSeconds;
  }

  public void setQrStepSeconds(Integer qrStepSeconds) {
    this.qrStepSeconds = qrStepSeconds;
  }

  public UpdateAttendanceSettingsRequestDto alertRules(List<AttendanceAlertRuleDto> alertRules) {
    this.alertRules = alertRules;
    return this;
  }

  public UpdateAttendanceSettingsRequestDto addAlertRulesItem(AttendanceAlertRuleDto alertRulesItem) {
    if (this.alertRules == null) {
      this.alertRules = new ArrayList<>();
    }
    this.alertRules.add(alertRulesItem);
    return this;
  }

  /**
   * Level and visibility per alert type. Absent keeps the current rules.
   * @return alertRules
  */
  @Valid 
  @Schema(name = "alert_rules", description = "Level and visibility per alert type. Absent keeps the current rules.", required = false)
  public List<AttendanceAlertRuleDto> getAlertRules() {
    return alertRules;
  }

  public void setAlertRules(List<AttendanceAlertRuleDto> alertRules) {
    this.alertRules = alertRules;
  }

  public UpdateAttendanceSettingsRequestDto entryMode(AttendanceEntryModeDto entryMode) {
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

  public UpdateAttendanceSettingsRequestDto nextStudentKey(String nextStudentKey) {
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

  public UpdateAttendanceSettingsRequestDto absenceThresholdType(AbsenceThresholdTypeDto absenceThresholdType) {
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

  public UpdateAttendanceSettingsRequestDto absenceThresholdCount(Integer absenceThresholdCount) {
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

  public UpdateAttendanceSettingsRequestDto absenceThresholdPercent(Integer absenceThresholdPercent) {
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

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    UpdateAttendanceSettingsRequestDto updateAttendanceSettingsRequest = (UpdateAttendanceSettingsRequestDto) o;
    return Objects.equals(this.qrStepSeconds, updateAttendanceSettingsRequest.qrStepSeconds) &&
        Objects.equals(this.alertRules, updateAttendanceSettingsRequest.alertRules) &&
        Objects.equals(this.entryMode, updateAttendanceSettingsRequest.entryMode) &&
        Objects.equals(this.nextStudentKey, updateAttendanceSettingsRequest.nextStudentKey) &&
        Objects.equals(this.absenceThresholdType, updateAttendanceSettingsRequest.absenceThresholdType) &&
        Objects.equals(this.absenceThresholdCount, updateAttendanceSettingsRequest.absenceThresholdCount) &&
        Objects.equals(this.absenceThresholdPercent, updateAttendanceSettingsRequest.absenceThresholdPercent);
  }

  @Override
  public int hashCode() {
    return Objects.hash(qrStepSeconds, alertRules, entryMode, nextStudentKey, absenceThresholdType, absenceThresholdCount, absenceThresholdPercent);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateAttendanceSettingsRequestDto {\n");
    sb.append("    qrStepSeconds: ").append(toIndentedString(qrStepSeconds)).append("\n");
    sb.append("    alertRules: ").append(toIndentedString(alertRules)).append("\n");
    sb.append("    entryMode: ").append(toIndentedString(entryMode)).append("\n");
    sb.append("    nextStudentKey: ").append(toIndentedString(nextStudentKey)).append("\n");
    sb.append("    absenceThresholdType: ").append(toIndentedString(absenceThresholdType)).append("\n");
    sb.append("    absenceThresholdCount: ").append(toIndentedString(absenceThresholdCount)).append("\n");
    sb.append("    absenceThresholdPercent: ").append(toIndentedString(absenceThresholdPercent)).append("\n");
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

