package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceHistoryStudentDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceHistorySummaryDto;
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
 * AttendanceHistoryResponseDto
 */

@JsonTypeName("AttendanceHistoryResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceHistoryResponseDto {

  @JsonProperty("classes")
  @Valid
  private List<AttendanceClassDto> classes = new ArrayList<>();

  @JsonProperty("students")
  @Valid
  private List<AttendanceHistoryStudentDto> students = new ArrayList<>();

  @JsonProperty("summary")
  private AttendanceHistorySummaryDto summary;

  public AttendanceHistoryResponseDto classes(List<AttendanceClassDto> classes) {
    this.classes = classes;
    return this;
  }

  public AttendanceHistoryResponseDto addClassesItem(AttendanceClassDto classesItem) {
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

  public AttendanceHistoryResponseDto students(List<AttendanceHistoryStudentDto> students) {
    this.students = students;
    return this;
  }

  public AttendanceHistoryResponseDto addStudentsItem(AttendanceHistoryStudentDto studentsItem) {
    this.students.add(studentsItem);
    return this;
  }

  /**
   * Get students
   * @return students
  */
  @NotNull @Valid 
  @Schema(name = "students", required = true)
  public List<AttendanceHistoryStudentDto> getStudents() {
    return students;
  }

  public void setStudents(List<AttendanceHistoryStudentDto> students) {
    this.students = students;
  }

  public AttendanceHistoryResponseDto summary(AttendanceHistorySummaryDto summary) {
    this.summary = summary;
    return this;
  }

  /**
   * Get summary
   * @return summary
  */
  @NotNull @Valid 
  @Schema(name = "summary", required = true)
  public AttendanceHistorySummaryDto getSummary() {
    return summary;
  }

  public void setSummary(AttendanceHistorySummaryDto summary) {
    this.summary = summary;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceHistoryResponseDto attendanceHistoryResponse = (AttendanceHistoryResponseDto) o;
    return Objects.equals(this.classes, attendanceHistoryResponse.classes) &&
        Objects.equals(this.students, attendanceHistoryResponse.students) &&
        Objects.equals(this.summary, attendanceHistoryResponse.summary);
  }

  @Override
  public int hashCode() {
    return Objects.hash(classes, students, summary);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceHistoryResponseDto {\n");
    sb.append("    classes: ").append(toIndentedString(classes)).append("\n");
    sb.append("    students: ").append(toIndentedString(students)).append("\n");
    sb.append("    summary: ").append(toIndentedString(summary)).append("\n");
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

