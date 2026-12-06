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
 * CreateEnrollmentRequestDto
 */

@JsonTypeName("CreateEnrollmentRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateEnrollmentRequestDto {

  @JsonProperty("invitation_code")
  private String invitationCode;

  @JsonProperty("student_number")
  private String studentNumber;

  public CreateEnrollmentRequestDto invitationCode(String invitationCode) {
    this.invitationCode = invitationCode;
    return this;
  }

  /**
   * Get invitationCode
   * @return invitationCode
  */
  @NotNull @Size(min = 1, max = 50) 
  @Schema(name = "invitation_code", required = true)
  public String getInvitationCode() {
    return invitationCode;
  }

  public void setInvitationCode(String invitationCode) {
    this.invitationCode = invitationCode;
  }

  public CreateEnrollmentRequestDto studentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
    return this;
  }

  /**
   * Get studentNumber
   * @return studentNumber
  */
  @NotNull @Size(min = 1, max = 30)
  @Schema(name = "student_number", required = true)
  public String getStudentNumber() {
    return studentNumber;
  }

  public void setStudentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateEnrollmentRequestDto createEnrollmentRequest = (CreateEnrollmentRequestDto) o;
    return Objects.equals(this.invitationCode, createEnrollmentRequest.invitationCode) &&
        Objects.equals(this.studentNumber, createEnrollmentRequest.studentNumber);
  }

  @Override
  public int hashCode() {
    return Objects.hash(invitationCode, studentNumber);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateEnrollmentRequestDto {\n");
    sb.append("    invitationCode: ").append(toIndentedString(invitationCode)).append("\n");
    sb.append("    studentNumber: ").append(toIndentedString(studentNumber)).append("\n");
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

