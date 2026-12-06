package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceHistoryStudentDto
 */

@JsonTypeName("AttendanceHistoryStudent")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceHistoryStudentDto {

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("full_name")
  private String fullName;

  @JsonProperty("email")
  private String email;

  @JsonProperty("student_number")
  private String studentNumber;

  @JsonProperty("status_by_class")
  @Valid
  private Map<String, UUID> statusByClass = new HashMap<>();

  @JsonProperty("tags_by_class")
  @Valid
  private Map<String, List<UUID>> tagsByClass = null;

  @JsonProperty("observation_by_class")
  @Valid
  private Map<String, String> observationByClass = null;

  @JsonProperty("absences")
  private BigDecimal absences;

  @JsonProperty("attendance_percent")
  private BigDecimal attendancePercent;

  @JsonProperty("flagged")
  private Boolean flagged;

  @JsonProperty("observation")
  private String observation;

  public AttendanceHistoryStudentDto studentId(UUID studentId) {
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

  public AttendanceHistoryStudentDto fullName(String fullName) {
    this.fullName = fullName;
    return this;
  }

  /**
   * Get fullName
   * @return fullName
  */
  
  @Schema(name = "full_name", required = false)
  public String getFullName() {
    return fullName;
  }

  public void setFullName(String fullName) {
    this.fullName = fullName;
  }

  public AttendanceHistoryStudentDto email(String email) {
    this.email = email;
    return this;
  }

  /**
   * Get email
   * @return email
  */
  
  @Schema(name = "email", required = false)
  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public AttendanceHistoryStudentDto studentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
    return this;
  }

  /**
   * Student number (legajo); null when the student declared none.
   * @return studentNumber
  */
  
  @Schema(name = "student_number", description = "Student number (legajo); null when the student declared none.", required = false)
  public String getStudentNumber() {
    return studentNumber;
  }

  public void setStudentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
  }

  public AttendanceHistoryStudentDto statusByClass(Map<String, UUID> statusByClass) {
    this.statusByClass = statusByClass;
    return this;
  }

  public AttendanceHistoryStudentDto putStatusByClassItem(String key, UUID statusByClassItem) {
    this.statusByClass.put(key, statusByClassItem);
    return this;
  }

  /**
   * Present or absent status id per class id; a class without entry counts as absent.
   * @return statusByClass
  */
  @NotNull @Valid 
  @Schema(name = "status_by_class", description = "Present or absent status id per class id; a class without entry counts as absent.", required = true)
  public Map<String, UUID> getStatusByClass() {
    return statusByClass;
  }

  public void setStatusByClass(Map<String, UUID> statusByClass) {
    this.statusByClass = statusByClass;
  }

  public AttendanceHistoryStudentDto tagsByClass(Map<String, List<UUID>> tagsByClass) {
    this.tagsByClass = tagsByClass;
    return this;
  }

  public AttendanceHistoryStudentDto putTagsByClassItem(String key, List<UUID> tagsByClassItem) {
    if (this.tagsByClass == null) {
      this.tagsByClass = new HashMap<>();
    }
    this.tagsByClass.put(key, tagsByClassItem);
    return this;
  }

  /**
   * Complementary status ids per class id; a class without entry has no tags.
   * @return tagsByClass
  */
  @Valid 
  @Schema(name = "tags_by_class", description = "Complementary status ids per class id; a class without entry has no tags.", required = false)
  public Map<String, List<UUID>> getTagsByClass() {
    return tagsByClass;
  }

  public void setTagsByClass(Map<String, List<UUID>> tagsByClass) {
    this.tagsByClass = tagsByClass;
  }

  public AttendanceHistoryStudentDto observationByClass(Map<String, String> observationByClass) {
    this.observationByClass = observationByClass;
    return this;
  }

  public AttendanceHistoryStudentDto putObservationByClassItem(String key, String observationByClassItem) {
    if (this.observationByClass == null) {
      this.observationByClass = new HashMap<>();
    }
    this.observationByClass.put(key, observationByClassItem);
    return this;
  }

  /**
   * Note of the professor per class id; a class without entry has no note.
   * @return observationByClass
  */
  
  @Schema(name = "observation_by_class", description = "Note of the professor per class id; a class without entry has no note.", required = false)
  public Map<String, String> getObservationByClass() {
    return observationByClass;
  }

  public void setObservationByClass(Map<String, String> observationByClass) {
    this.observationByClass = observationByClass;
  }

  public AttendanceHistoryStudentDto absences(BigDecimal absences) {
    this.absences = absences;
    return this;
  }

  /**
   * Classes counted minus the classes attended; a class without entry counts as absent. A QR class still open counts.
   * @return absences
  */
  @NotNull @Valid 
  @Schema(name = "absences", description = "Classes counted minus the classes attended; a class without entry counts as absent. A QR class still open counts.", required = true)
  public BigDecimal getAbsences() {
    return absences;
  }

  public void setAbsences(BigDecimal absences) {
    this.absences = absences;
  }

  public AttendanceHistoryStudentDto attendancePercent(BigDecimal attendancePercent) {
    this.attendancePercent = attendancePercent;
    return this;
  }

  /**
   * Null when there are no counted classes.
   * @return attendancePercent
  */
  @Valid 
  @Schema(name = "attendance_percent", description = "Null when there are no counted classes.", required = false)
  public BigDecimal getAttendancePercent() {
    return attendancePercent;
  }

  public void setAttendancePercent(BigDecimal attendancePercent) {
    this.attendancePercent = attendancePercent;
  }

  public AttendanceHistoryStudentDto flagged(Boolean flagged) {
    this.flagged = flagged;
    return this;
  }

  /**
   * Get flagged
   * @return flagged
  */
  @NotNull 
  @Schema(name = "flagged", required = true)
  public Boolean getFlagged() {
    return flagged;
  }

  public void setFlagged(Boolean flagged) {
    this.flagged = flagged;
  }

  public AttendanceHistoryStudentDto observation(String observation) {
    this.observation = observation;
    return this;
  }

  /**
   * General note of the professors about the absences of the student.
   * @return observation
  */
  
  @Schema(name = "observation", description = "General note of the professors about the absences of the student.", required = false)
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
    AttendanceHistoryStudentDto attendanceHistoryStudent = (AttendanceHistoryStudentDto) o;
    return Objects.equals(this.studentId, attendanceHistoryStudent.studentId) &&
        Objects.equals(this.fullName, attendanceHistoryStudent.fullName) &&
        Objects.equals(this.email, attendanceHistoryStudent.email) &&
        Objects.equals(this.studentNumber, attendanceHistoryStudent.studentNumber) &&
        Objects.equals(this.statusByClass, attendanceHistoryStudent.statusByClass) &&
        Objects.equals(this.tagsByClass, attendanceHistoryStudent.tagsByClass) &&
        Objects.equals(this.observationByClass, attendanceHistoryStudent.observationByClass) &&
        Objects.equals(this.absences, attendanceHistoryStudent.absences) &&
        Objects.equals(this.attendancePercent, attendanceHistoryStudent.attendancePercent) &&
        Objects.equals(this.flagged, attendanceHistoryStudent.flagged) &&
        Objects.equals(this.observation, attendanceHistoryStudent.observation);
  }

  @Override
  public int hashCode() {
    return Objects.hash(studentId, fullName, email, studentNumber, statusByClass, tagsByClass, observationByClass, absences, attendancePercent, flagged, observation);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceHistoryStudentDto {\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    fullName: ").append(toIndentedString(fullName)).append("\n");
    sb.append("    email: ").append(toIndentedString(email)).append("\n");
    sb.append("    studentNumber: ").append(toIndentedString(studentNumber)).append("\n");
    sb.append("    statusByClass: ").append(toIndentedString(statusByClass)).append("\n");
    sb.append("    tagsByClass: ").append(toIndentedString(tagsByClass)).append("\n");
    sb.append("    observationByClass: ").append(toIndentedString(observationByClass)).append("\n");
    sb.append("    absences: ").append(toIndentedString(absences)).append("\n");
    sb.append("    attendancePercent: ").append(toIndentedString(attendancePercent)).append("\n");
    sb.append("    flagged: ").append(toIndentedString(flagged)).append("\n");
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

