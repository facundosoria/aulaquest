package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceRankingEntryDto;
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
 * AttendanceRankingDto
 */

@JsonTypeName("AttendanceRanking")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceRankingDto {

  @JsonProperty("entries")
  @Valid
  private List<AttendanceRankingEntryDto> entries = new ArrayList<>();

  @JsonProperty("classes_given")
  private Integer classesGiven;

  public AttendanceRankingDto entries(List<AttendanceRankingEntryDto> entries) {
    this.entries = entries;
    return this;
  }

  public AttendanceRankingDto addEntriesItem(AttendanceRankingEntryDto entriesItem) {
    this.entries.add(entriesItem);
    return this;
  }

  /**
   * Get entries
   * @return entries
  */
  @NotNull @Valid 
  @Schema(name = "entries", required = true)
  public List<AttendanceRankingEntryDto> getEntries() {
    return entries;
  }

  public void setEntries(List<AttendanceRankingEntryDto> entries) {
    this.entries = entries;
  }

  public AttendanceRankingDto classesGiven(Integer classesGiven) {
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

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceRankingDto attendanceRanking = (AttendanceRankingDto) o;
    return Objects.equals(this.entries, attendanceRanking.entries) &&
        Objects.equals(this.classesGiven, attendanceRanking.classesGiven);
  }

  @Override
  public int hashCode() {
    return Objects.hash(entries, classesGiven);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceRankingDto {\n");
    sb.append("    entries: ").append(toIndentedString(entries)).append("\n");
    sb.append("    classesGiven: ").append(toIndentedString(classesGiven)).append("\n");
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

