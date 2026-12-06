package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentStatusDto;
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
 * EnrollmentResponseDto
 */

@JsonTypeName("EnrollmentResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class EnrollmentResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("student_id")
  private UUID studentId;

  @JsonProperty("student_number")
  private String studentNumber;

  @JsonProperty("institutional_email")
  private String institutionalEmail;

  @JsonProperty("status")
  private EnrollmentStatusDto status;

  @JsonProperty("enrollment_type")
  private String enrollmentType;

  @JsonProperty("final_academic_status")
  private String finalAcademicStatus;

  @JsonProperty("decision_reason")
  private String decisionReason;

  @JsonProperty("active")
  private Boolean active;

  @JsonProperty("created_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime createdAt;

  public EnrollmentResponseDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @Valid 
  @Schema(name = "id", required = false)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public EnrollmentResponseDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @Valid 
  @Schema(name = "course_cohort_id", required = false)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public EnrollmentResponseDto studentId(UUID studentId) {
    this.studentId = studentId;
    return this;
  }

  /**
   * Get studentId
   * @return studentId
  */
  @Valid 
  @Schema(name = "student_id", required = false)
  public UUID getStudentId() {
    return studentId;
  }

  public void setStudentId(UUID studentId) {
    this.studentId = studentId;
  }

  public EnrollmentResponseDto studentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
    return this;
  }

  /**
   * Student number declared when enrolling. Null on enrollments created before this field existed. 
   * @return studentNumber
  */
  
  @Schema(name = "student_number", description = "Student number declared when enrolling. Null on enrollments created before this field existed. ", required = false)
  public String getStudentNumber() {
    return studentNumber;
  }

  public void setStudentNumber(String studentNumber) {
    this.studentNumber = studentNumber;
  }

  public EnrollmentResponseDto institutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
    return this;
  }

  /**
   * Institutional email reported by the users service when the student registered. Null when the enrollment was created over HTTP or before this field existed. 
   * @return institutionalEmail
  */
  
  @Schema(name = "institutional_email", description = "Institutional email reported by the users service when the student registered. Null when the enrollment was created over HTTP or before this field existed. ", required = false)
  public String getInstitutionalEmail() {
    return institutionalEmail;
  }

  public void setInstitutionalEmail(String institutionalEmail) {
    this.institutionalEmail = institutionalEmail;
  }

  public EnrollmentResponseDto status(EnrollmentStatusDto status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @Valid 
  @Schema(name = "status", required = false)
  public EnrollmentStatusDto getStatus() {
    return status;
  }

  public void setStatus(EnrollmentStatusDto status) {
    this.status = status;
  }

  public EnrollmentResponseDto enrollmentType(String enrollmentType) {
    this.enrollmentType = enrollmentType;
    return this;
  }

  /**
   * Get enrollmentType
   * @return enrollmentType
  */
  
  @Schema(name = "enrollment_type", required = false)
  public String getEnrollmentType() {
    return enrollmentType;
  }

  public void setEnrollmentType(String enrollmentType) {
    this.enrollmentType = enrollmentType;
  }

  public EnrollmentResponseDto finalAcademicStatus(String finalAcademicStatus) {
    this.finalAcademicStatus = finalAcademicStatus;
    return this;
  }

  /**
   * Get finalAcademicStatus
   * @return finalAcademicStatus
  */
  
  @Schema(name = "final_academic_status", required = false)
  public String getFinalAcademicStatus() {
    return finalAcademicStatus;
  }

  public void setFinalAcademicStatus(String finalAcademicStatus) {
    this.finalAcademicStatus = finalAcademicStatus;
  }

  public EnrollmentResponseDto decisionReason(String decisionReason) {
    this.decisionReason = decisionReason;
    return this;
  }

  /**
   * Get decisionReason
   * @return decisionReason
  */
  
  @Schema(name = "decision_reason", required = false)
  public String getDecisionReason() {
    return decisionReason;
  }

  public void setDecisionReason(String decisionReason) {
    this.decisionReason = decisionReason;
  }

  public EnrollmentResponseDto active(Boolean active) {
    this.active = active;
    return this;
  }

  /**
   * Get active
   * @return active
  */
  
  @Schema(name = "active", required = false)
  public Boolean getActive() {
    return active;
  }

  public void setActive(Boolean active) {
    this.active = active;
  }

  public EnrollmentResponseDto createdAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
    return this;
  }

  /**
   * Get createdAt
   * @return createdAt
  */
  @Valid 
  @Schema(name = "created_at", required = false)
  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    EnrollmentResponseDto enrollmentResponse = (EnrollmentResponseDto) o;
    return Objects.equals(this.id, enrollmentResponse.id) &&
        Objects.equals(this.courseCohortId, enrollmentResponse.courseCohortId) &&
        Objects.equals(this.studentId, enrollmentResponse.studentId) &&
        Objects.equals(this.studentNumber, enrollmentResponse.studentNumber) &&
        Objects.equals(this.institutionalEmail, enrollmentResponse.institutionalEmail) &&
        Objects.equals(this.status, enrollmentResponse.status) &&
        Objects.equals(this.enrollmentType, enrollmentResponse.enrollmentType) &&
        Objects.equals(this.finalAcademicStatus, enrollmentResponse.finalAcademicStatus) &&
        Objects.equals(this.decisionReason, enrollmentResponse.decisionReason) &&
        Objects.equals(this.active, enrollmentResponse.active) &&
        Objects.equals(this.createdAt, enrollmentResponse.createdAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseCohortId, studentId, studentNumber, institutionalEmail, status, enrollmentType, finalAcademicStatus, decisionReason, active, createdAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class EnrollmentResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    studentId: ").append(toIndentedString(studentId)).append("\n");
    sb.append("    studentNumber: ").append(toIndentedString(studentNumber)).append("\n");
    sb.append("    institutionalEmail: ").append(toIndentedString(institutionalEmail)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    enrollmentType: ").append(toIndentedString(enrollmentType)).append("\n");
    sb.append("    finalAcademicStatus: ").append(toIndentedString(finalAcademicStatus)).append("\n");
    sb.append("    decisionReason: ").append(toIndentedString(decisionReason)).append("\n");
    sb.append("    active: ").append(toIndentedString(active)).append("\n");
    sb.append("    createdAt: ").append(toIndentedString(createdAt)).append("\n");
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

