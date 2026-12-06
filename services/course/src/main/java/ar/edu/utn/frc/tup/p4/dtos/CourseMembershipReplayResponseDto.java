package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseMembershipReplayResponseDto
 */

@JsonTypeName("CourseMembershipReplayResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseMembershipReplayResponseDto {

  @JsonProperty("professors")
  private Integer professors;

  @JsonProperty("students")
  private Integer students;

  public CourseMembershipReplayResponseDto professors(Integer professors) {
    this.professors = professors;
    return this;
  }

  /**
   * Number of professor assignment snapshots published
   * @return professors
  */
  
  @Schema(name = "professors", example = "12", description = "Number of professor assignment snapshots published", required = false)
  public Integer getProfessors() {
    return professors;
  }

  public void setProfessors(Integer professors) {
    this.professors = professors;
  }

  public CourseMembershipReplayResponseDto students(Integer students) {
    this.students = students;
    return this;
  }

  /**
   * Number of student enrollment snapshots published
   * @return students
  */
  
  @Schema(name = "students", example = "150", description = "Number of student enrollment snapshots published", required = false)
  public Integer getStudents() {
    return students;
  }

  public void setStudents(Integer students) {
    this.students = students;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseMembershipReplayResponseDto courseMembershipReplayResponse = (CourseMembershipReplayResponseDto) o;
    return Objects.equals(this.professors, courseMembershipReplayResponse.professors) &&
        Objects.equals(this.students, courseMembershipReplayResponse.students);
  }

  @Override
  public int hashCode() {
    return Objects.hash(professors, students);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseMembershipReplayResponseDto {\n");
    sb.append("    professors: ").append(toIndentedString(professors)).append("\n");
    sb.append("    students: ").append(toIndentedString(students)).append("\n");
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

