package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStatusDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.util.ArrayList;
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
 * AttendanceMyHistoryDto
 */

@JsonTypeName("AttendanceMyHistory")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceMyHistoryDto {

  @JsonProperty("classes")
  @Valid
  private List<AttendanceClassDto> classes = new ArrayList<>();

  @JsonProperty("statuses")
  @Valid
  private List<AttendanceStatusDto> statuses = new ArrayList<>();

  @JsonProperty("status_by_class")
  @Valid
  private Map<String, UUID> statusByClass = new HashMap<>();

  @JsonProperty("tags_by_class")
  @Valid
  private Map<String, List<UUID>> tagsByClass = null;

  @JsonProperty("observation_by_class")
  @Valid
  private Map<String, String> observationByClass = null;

  @JsonProperty("classes_given")
  private Integer classesGiven;

  @JsonProperty("absences")
  private BigDecimal absences;

  @JsonProperty("attendance_percent")
  private BigDecimal attendancePercent;

  @JsonProperty("flagged")
  private Boolean flagged;

  @JsonProperty("observation")
  private String observation;

  public AttendanceMyHistoryDto classes(List<AttendanceClassDto> classes) {
    this.classes = classes;
    return this;
  }

  public AttendanceMyHistoryDto addClassesItem(AttendanceClassDto classesItem) {
    this.classes.add(classesItem);
    return this;
  }

  /**
   * Get classes
   * @return classes
  */
  @NotNull @Valid 
  @Schema(name = "classes", required = true)
  public List<AttendanceClassDto> getClasses() {
    return classes;
  }

  public void setClasses(List<AttendanceClassDto> classes) {
    this.classes = classes;
  }

  public AttendanceMyHistoryDto statuses(List<AttendanceStatusDto> statuses) {
    this.statuses = statuses;
    return this;
  }

  public AttendanceMyHistoryDto addStatusesItem(AttendanceStatusDto statusesItem) {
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

  public AttendanceMyHistoryDto statusByClass(Map<String, UUID> statusByClass) {
    this.statusByClass = statusByClass;
    return this;
  }

  public AttendanceMyHistoryDto putStatusByClassItem(String key, UUID statusByClassItem) {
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

  public AttendanceMyHistoryDto tagsByClass(Map<String, List<UUID>> tagsByClass) {
    this.tagsByClass = tagsByClass;
    return this;
  }

  public AttendanceMyHistoryDto putTagsByClassItem(String key, List<UUID> tagsByClassItem) {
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

  public AttendanceMyHistoryDto observationByClass(Map<String, String> observationByClass) {
    this.observationByClass = observationByClass;
    return this;
  }

  public AttendanceMyHistoryDto putObservationByClassItem(String key, String observationByClassItem) {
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

  public AttendanceMyHistoryDto classesGiven(Integer classesGiven) {
    this.classesGiven = classesGiven;
    return this;
  }

  /**
   * Classes of the cohort that count in the metrics. Every class counts, a QR class still open included: a student nobody has marked is absent until they register.
   * @return classesGiven
  */
  @NotNull 
  @Schema(name = "classes_given", description = "Classes of the cohort that count in the metrics. Every class counts, a QR class still open included: a student nobody has marked is absent until they register.", required = true)
  public Integer getClassesGiven() {
    return classesGiven;
  }

  public void setClassesGiven(Integer classesGiven) {
    this.classesGiven = classesGiven;
  }

  public AttendanceMyHistoryDto absences(BigDecimal absences) {
    this.absences = absences;
    return this;
  }

  /**
   * Sum over the counted classes of (1 - status value); unmarked counts as a full absence. A QR class still open counts.
   * @return absences
  */
  @NotNull @Valid 
  @Schema(name = "absences", description = "Sum over the counted classes of (1 - status value); unmarked counts as a full absence. A QR class still open counts.", required = true)
  public BigDecimal getAbsences() {
    return absences;
  }

  public void setAbsences(BigDecimal absences) {
    this.absences = absences;
  }

  public AttendanceMyHistoryDto attendancePercent(BigDecimal attendancePercent) {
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

  public AttendanceMyHistoryDto flagged(Boolean flagged) {
    this.flagged = flagged;
    return this;
  }

  /**
   * Whether the student reached the absence threshold of the cohort.
   * @return flagged
  */
  @NotNull 
  @Schema(name = "flagged", description = "Whether the student reached the absence threshold of the cohort.", required = true)
  public Boolean getFlagged() {
    return flagged;
  }

  public void setFlagged(Boolean flagged) {
    this.flagged = flagged;
  }

  public AttendanceMyHistoryDto observation(String observation) {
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
    AttendanceMyHistoryDto attendanceMyHistory = (AttendanceMyHistoryDto) o;
    return Objects.equals(this.classes, attendanceMyHistory.classes) &&
        Objects.equals(this.statuses, attendanceMyHistory.statuses) &&
        Objects.equals(this.statusByClass, attendanceMyHistory.statusByClass) &&
        Objects.equals(this.tagsByClass, attendanceMyHistory.tagsByClass) &&
        Objects.equals(this.observationByClass, attendanceMyHistory.observationByClass) &&
        Objects.equals(this.classesGiven, attendanceMyHistory.classesGiven) &&
        Objects.equals(this.absences, attendanceMyHistory.absences) &&
        Objects.equals(this.attendancePercent, attendanceMyHistory.attendancePercent) &&
        Objects.equals(this.flagged, attendanceMyHistory.flagged) &&
        Objects.equals(this.observation, attendanceMyHistory.observation);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classes, statuses, statusByClass, tagsByClass, observationByClass, classesGiven, absences, attendancePercent, flagged, observation);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceMyHistoryDto {\n");
    sb.append("    classes: ").append(toIndentedString(classes)).append("\n");
    sb.append("    statuses: ").append(toIndentedString(statuses)).append("\n");
    sb.append("    statusByClass: ").append(toIndentedString(statusByClass)).append("\n");
    sb.append("    tagsByClass: ").append(toIndentedString(tagsByClass)).append("\n");
    sb.append("    observationByClass: ").append(toIndentedString(observationByClass)).append("\n");
    sb.append("    classesGiven: ").append(toIndentedString(classesGiven)).append("\n");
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

