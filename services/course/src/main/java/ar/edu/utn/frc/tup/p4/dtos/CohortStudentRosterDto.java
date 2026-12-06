package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import ar.edu.utn.frc.tup.p4.dtos.CohortRosterStudentDto;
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
 * CohortStudentRosterDto
 */

@JsonTypeName("CohortStudentRoster")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CohortStudentRosterDto {

  @JsonProperty("students")
  @Valid
  private List<CohortRosterStudentDto> students = new ArrayList<>();

  @JsonProperty("total")
  private Integer total;

  @JsonProperty("truncated")
  private Boolean truncated;

  public CohortStudentRosterDto students(List<CohortRosterStudentDto> students) {
    this.students = students;
    return this;
  }

  public CohortStudentRosterDto addStudentsItem(CohortRosterStudentDto studentsItem) {
    this.students.add(studentsItem);
    return this;
  }

  /**
   * Students ordered by name, at most 200
   * @return students
  */
  @NotNull @Valid 
  @Schema(name = "students", description = "Students ordered by name, at most 200", required = true)
  public List<CohortRosterStudentDto> getStudents() {
    return students;
  }

  public void setStudents(List<CohortRosterStudentDto> students) {
    this.students = students;
  }

  public CohortStudentRosterDto total(Integer total) {
    this.total = total;
    return this;
  }

  /**
   * Students of the cohort, including the ones left out by the cap
   * @return total
  */
  @NotNull 
  @Schema(name = "total", description = "Students of the cohort, including the ones left out by the cap", required = true)
  public Integer getTotal() {
    return total;
  }

  public void setTotal(Integer total) {
    this.total = total;
  }

  public CohortStudentRosterDto truncated(Boolean truncated) {
    this.truncated = truncated;
    return this;
  }

  /**
   * True when the cohort has more students than the list carries
   * @return truncated
  */
  @NotNull 
  @Schema(name = "truncated", description = "True when the cohort has more students than the list carries", required = true)
  public Boolean getTruncated() {
    return truncated;
  }

  public void setTruncated(Boolean truncated) {
    this.truncated = truncated;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortStudentRosterDto cohortStudentRoster = (CohortStudentRosterDto) o;
    return Objects.equals(this.students, cohortStudentRoster.students) &&
        Objects.equals(this.total, cohortStudentRoster.total) &&
        Objects.equals(this.truncated, cohortStudentRoster.truncated);
  }

  @Override
  public int hashCode() {
    return Objects.hash(students, total, truncated);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortStudentRosterDto {\n");
    sb.append("    students: ").append(toIndentedString(students)).append("\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
    sb.append("    truncated: ").append(toIndentedString(truncated)).append("\n");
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
