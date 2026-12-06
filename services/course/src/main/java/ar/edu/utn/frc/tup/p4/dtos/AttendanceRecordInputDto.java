package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceRecordInputDto
 */

@JsonTypeName("AttendanceRecordInput")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceRecordInputDto {

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("status_id")
  private UUID statusId;

  @JsonProperty("tag_ids")
  @Valid
  private List<UUID> tagIds = null;

  @JsonProperty("observation")
  private String observation;

  public AttendanceRecordInputDto studentId(UUID studentId) {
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

  public AttendanceRecordInputDto statusId(UUID statusId) {
    this.statusId = statusId;
    return this;
  }

  /**
   * The present or the absent system status.
   * @return statusId
  */
  @NotNull @Valid 
  @Schema(name = "status_id", description = "The present or the absent system status.", required = true)
  public UUID getStatusId() {
    return statusId;
  }

  public void setStatusId(UUID statusId) {
    this.statusId = statusId;
  }

  public AttendanceRecordInputDto tagIds(List<UUID> tagIds) {
    this.tagIds = tagIds;
    return this;
  }

  public AttendanceRecordInputDto addTagIdsItem(UUID tagIdsItem) {
    if (this.tagIds == null) {
      this.tagIds = new ArrayList<>();
    }
    this.tagIds.add(tagIdsItem);
    return this;
  }

  /**
   * Complementary statuses that go with the mark. Overwrites the previous ones.
   * @return tagIds
  */
  @Valid 
  @Schema(name = "tag_ids", description = "Complementary statuses that go with the mark. Overwrites the previous ones.", required = false)
  public List<UUID> getTagIds() {
    return tagIds;
  }

  public void setTagIds(List<UUID> tagIds) {
    this.tagIds = tagIds;
  }

  public AttendanceRecordInputDto observation(String observation) {
    this.observation = observation;
    return this;
  }

  /**
   * Free note about this attendance, up to 200 characters; blank clears it.
   * @return observation
  */
  
  @Schema(name = "observation", description = "Free note about this attendance, up to 200 characters; blank clears it.", required = false)
  public String getObservation() {
    return observation;
  }

  public void setObservation(String observation) {
    this.observation = observation;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceRecordInputDto attendanceRecordInput = (AttendanceRecordInputDto) o;
    return Objects.equals(this.studentId, attendanceRecordInput.studentId) &&
        Objects.equals(this.statusId, attendanceRecordInput.statusId) &&
        Objects.equals(this.tagIds, attendanceRecordInput.tagIds) &&
        Objects.equals(this.observation, attendanceRecordInput.observation);
  }

  @Override
  public int hashCode() {
    return Objects.hash(studentId, statusId, tagIds, observation);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceRecordInputDto {\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    statusId: ").append(toIndentedString(statusId)).append("\n");
    sb.append("    tagIds: ").append(toIndentedString(tagIds)).append("\n");
    sb.append("    observation: ").append(toIndentedString(observation)).append("\n");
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

