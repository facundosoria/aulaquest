package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceLiveRecordDto;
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
 * AttendanceLiveDto
 */

@JsonTypeName("AttendanceLive")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceLiveDto {

  @JsonProperty("present")
  private Integer present;

  @JsonProperty("total")
  private Integer total;

  @JsonProperty("class_status")
  private AttendanceClassStatusDto classStatus;

  @JsonProperty("records")
  @Valid
  private List<AttendanceLiveRecordDto> records = new ArrayList<>();

  @JsonProperty("alerts")
  @Valid
  private List<AttendanceAlertDto> alerts = new ArrayList<>();

  @JsonProperty("hidden_alerts_count")
  private Integer hiddenAlertsCount;

  public AttendanceLiveDto present(Integer present) {
    this.present = present;
    return this;
  }

  /**
   * Students whose status counts as attendance (value above 0).
   * @return present
  */
  @NotNull 
  @Schema(name = "present", description = "Students whose status counts as attendance (value above 0).", required = true)
  public Integer getPresent() {
    return present;
  }

  public void setPresent(Integer present) {
    this.present = present;
  }

  public AttendanceLiveDto total(Integer total) {
    this.total = total;
    return this;
  }

  /**
   * Get total
   * @return total
  */
  @NotNull 
  @Schema(name = "total", required = true)
  public Integer getTotal() {
    return total;
  }

  public void setTotal(Integer total) {
    this.total = total;
  }

  public AttendanceLiveDto classStatus(AttendanceClassStatusDto classStatus) {
    this.classStatus = classStatus;
    return this;
  }

  /**
   * Get classStatus
   * @return classStatus
  */
  @NotNull @Valid 
  @Schema(name = "class_status", required = true)
  public AttendanceClassStatusDto getClassStatus() {
    return classStatus;
  }

  public void setClassStatus(AttendanceClassStatusDto classStatus) {
    this.classStatus = classStatus;
  }

  public AttendanceLiveDto records(List<AttendanceLiveRecordDto> records) {
    this.records = records;
    return this;
  }

  public AttendanceLiveDto addRecordsItem(AttendanceLiveRecordDto recordsItem) {
    this.records.add(recordsItem);
    return this;
  }

  /**
   * Get records
   * @return records
  */
  @NotNull @Valid 
  @Schema(name = "records", required = true)
  public List<AttendanceLiveRecordDto> getRecords() {
    return records;
  }

  public void setRecords(List<AttendanceLiveRecordDto> records) {
    this.records = records;
  }

  public AttendanceLiveDto alerts(List<AttendanceAlertDto> alerts) {
    this.alerts = alerts;
    return this;
  }

  public AttendanceLiveDto addAlertsItem(AttendanceAlertDto alertsItem) {
    this.alerts.add(alertsItem);
    return this;
  }

  /**
   * Get alerts
   * @return alerts
  */
  @NotNull @Valid 
  @Schema(name = "alerts", required = true)
  public List<AttendanceAlertDto> getAlerts() {
    return alerts;
  }

  public void setAlerts(List<AttendanceAlertDto> alerts) {
    this.alerts = alerts;
  }

  public AttendanceLiveDto hiddenAlertsCount(Integer hiddenAlertsCount) {
    this.hiddenAlertsCount = hiddenAlertsCount;
    return this;
  }

  /**
   * Get hiddenAlertsCount
   * @return hiddenAlertsCount
  */
  @NotNull 
  @Schema(name = "hidden_alerts_count", required = true)
  public Integer getHiddenAlertsCount() {
    return hiddenAlertsCount;
  }

  public void setHiddenAlertsCount(Integer hiddenAlertsCount) {
    this.hiddenAlertsCount = hiddenAlertsCount;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceLiveDto attendanceLive = (AttendanceLiveDto) o;
    return Objects.equals(this.present, attendanceLive.present) &&
        Objects.equals(this.total, attendanceLive.total) &&
        Objects.equals(this.classStatus, attendanceLive.classStatus) &&
        Objects.equals(this.records, attendanceLive.records) &&
        Objects.equals(this.alerts, attendanceLive.alerts) &&
        Objects.equals(this.hiddenAlertsCount, attendanceLive.hiddenAlertsCount);
  }

  @Override
  public int hashCode() {
    return Objects.hash(present, total, classStatus, records, alerts, hiddenAlertsCount);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceLiveDto {\n");
    sb.append("    present: ").append(toIndentedString(present)).append("\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
    sb.append("    classStatus: ").append(toIndentedString(classStatus)).append("\n");
    sb.append("    records: ").append(toIndentedString(records)).append("\n");
    sb.append("    alerts: ").append(toIndentedString(alerts)).append("\n");
    sb.append("    hiddenAlertsCount: ").append(toIndentedString(hiddenAlertsCount)).append("\n");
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

