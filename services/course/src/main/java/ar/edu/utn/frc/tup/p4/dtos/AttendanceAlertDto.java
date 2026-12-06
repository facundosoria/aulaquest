package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertLevelDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.NetworkZoneDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceAlertDto
 */

@JsonTypeName("AttendanceAlert")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceAlertDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("type")
  private AttendanceAlertTypeDto type;

  @JsonProperty("level")
  private AttendanceAlertLevelDto level;

  @JsonProperty("network_zone")
  private NetworkZoneDto networkZone;

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("related_student_id")
  private UUID relatedStudentId;

  @JsonProperty("created_datetime")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime createdDatetime;

  public AttendanceAlertDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @NotNull @Valid 
  @Schema(name = "id", required = true)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public AttendanceAlertDto type(AttendanceAlertTypeDto type) {
    this.type = type;
    return this;
  }

  /**
   * Get type
   * @return type
  */
  @NotNull @Valid 
  @Schema(name = "type", required = true)
  public AttendanceAlertTypeDto getType() {
    return type;
  }

  public void setType(AttendanceAlertTypeDto type) {
    this.type = type;
  }

  public AttendanceAlertDto level(AttendanceAlertLevelDto level) {
    this.level = level;
    return this;
  }

  /**
   * Get level
   * @return level
  */
  @NotNull @Valid 
  @Schema(name = "level", required = true)
  public AttendanceAlertLevelDto getLevel() {
    return level;
  }

  public void setLevel(AttendanceAlertLevelDto level) {
    this.level = level;
  }

  public AttendanceAlertDto networkZone(NetworkZoneDto networkZone) {
    this.networkZone = networkZone;
    return this;
  }

  /**
   * Get networkZone
   * @return networkZone
  */
  @NotNull @Valid 
  @Schema(name = "network_zone", required = true)
  public NetworkZoneDto getNetworkZone() {
    return networkZone;
  }

  public void setNetworkZone(NetworkZoneDto networkZone) {
    this.networkZone = networkZone;
  }

  public AttendanceAlertDto studentId(UUID studentId) {
    this.studentId = studentId;
    return this;
  }

  /**
   * Get studentId
   * @return studentId
  */
  @NotNull @Valid 
  @Schema(name = "student_id", required = true)
  public UUID getStudentId() {
    return studentId;
  }

  public void setStudentId(UUID studentId) {
    this.studentId = studentId;
  }

  public AttendanceAlertDto relatedStudentId(UUID relatedStudentId) {
    this.relatedStudentId = relatedStudentId;
    return this;
  }

  /**
   * Get relatedStudentId
   * @return relatedStudentId
  */
  @Valid 
  @Schema(name = "related_student_id", required = false)
  public UUID getRelatedStudentId() {
    return relatedStudentId;
  }

  public void setRelatedStudentId(UUID relatedStudentId) {
    this.relatedStudentId = relatedStudentId;
  }

  public AttendanceAlertDto createdDatetime(OffsetDateTime createdDatetime) {
    this.createdDatetime = createdDatetime;
    return this;
  }

  /**
   * Get createdDatetime
   * @return createdDatetime
  */
  @NotNull @Valid 
  @Schema(name = "created_datetime", required = true)
  public OffsetDateTime getCreatedDatetime() {
    return createdDatetime;
  }

  public void setCreatedDatetime(OffsetDateTime createdDatetime) {
    this.createdDatetime = createdDatetime;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceAlertDto attendanceAlert = (AttendanceAlertDto) o;
    return Objects.equals(this.id, attendanceAlert.id) &&
        Objects.equals(this.type, attendanceAlert.type) &&
        Objects.equals(this.level, attendanceAlert.level) &&
        Objects.equals(this.networkZone, attendanceAlert.networkZone) &&
        Objects.equals(this.studentId, attendanceAlert.studentId) &&
        Objects.equals(this.relatedStudentId, attendanceAlert.relatedStudentId) &&
        Objects.equals(this.createdDatetime, attendanceAlert.createdDatetime);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, type, level, networkZone, studentId, relatedStudentId, createdDatetime);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceAlertDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    level: ").append(toIndentedString(level)).append("\n");
    sb.append("    networkZone: ").append(toIndentedString(networkZone)).append("\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    relatedStudentId: ").append(toIndentedString(relatedStudentId)).append("\n");
    sb.append("    createdDatetime: ").append(toIndentedString(createdDatetime)).append("\n");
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

