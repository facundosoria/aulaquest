package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterCsvErrorDto;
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
 * StudentRosterUploadSummaryDto
 */

@JsonTypeName("StudentRosterUploadSummary")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StudentRosterUploadSummaryDto {

  @JsonProperty("processed_count")
  private Integer processedCount;

  @JsonProperty("added_count")
  private Integer addedCount;

  @JsonProperty("duplicate_count")
  private Integer duplicateCount;

  @JsonProperty("rejected_count")
  private Integer rejectedCount;

  @JsonProperty("errors")
  @Valid
  private List<StudentRosterCsvErrorDto> errors = null;

  public StudentRosterUploadSummaryDto processedCount(Integer processedCount) {
    this.processedCount = processedCount;
    return this;
  }

  /**
   * Get processedCount
   * @return processedCount
  */
  
  @Schema(name = "processed_count", required = false)
  public Integer getProcessedCount() {
    return processedCount;
  }

  public void setProcessedCount(Integer processedCount) {
    this.processedCount = processedCount;
  }

  public StudentRosterUploadSummaryDto addedCount(Integer addedCount) {
    this.addedCount = addedCount;
    return this;
  }

  /**
   * Get addedCount
   * @return addedCount
  */
  
  @Schema(name = "added_count", required = false)
  public Integer getAddedCount() {
    return addedCount;
  }

  public void setAddedCount(Integer addedCount) {
    this.addedCount = addedCount;
  }

  public StudentRosterUploadSummaryDto duplicateCount(Integer duplicateCount) {
    this.duplicateCount = duplicateCount;
    return this;
  }

  /**
   * Get duplicateCount
   * @return duplicateCount
  */
  
  @Schema(name = "duplicate_count", required = false)
  public Integer getDuplicateCount() {
    return duplicateCount;
  }

  public void setDuplicateCount(Integer duplicateCount) {
    this.duplicateCount = duplicateCount;
  }

  public StudentRosterUploadSummaryDto rejectedCount(Integer rejectedCount) {
    this.rejectedCount = rejectedCount;
    return this;
  }

  /**
   * Get rejectedCount
   * @return rejectedCount
  */
  
  @Schema(name = "rejected_count", required = false)
  public Integer getRejectedCount() {
    return rejectedCount;
  }

  public void setRejectedCount(Integer rejectedCount) {
    this.rejectedCount = rejectedCount;
  }

  public StudentRosterUploadSummaryDto errors(List<StudentRosterCsvErrorDto> errors) {
    this.errors = errors;
    return this;
  }

  public StudentRosterUploadSummaryDto addErrorsItem(StudentRosterCsvErrorDto errorsItem) {
    if (this.errors == null) {
      this.errors = new ArrayList<>();
    }
    this.errors.add(errorsItem);
    return this;
  }

  /**
   * Get errors
   * @return errors
  */
  @Valid 
  @Schema(name = "errors", required = false)
  public List<StudentRosterCsvErrorDto> getErrors() {
    return errors;
  }

  public void setErrors(List<StudentRosterCsvErrorDto> errors) {
    this.errors = errors;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    StudentRosterUploadSummaryDto studentRosterUploadSummary = (StudentRosterUploadSummaryDto) o;
    return Objects.equals(this.processedCount, studentRosterUploadSummary.processedCount) &&
        Objects.equals(this.addedCount, studentRosterUploadSummary.addedCount) &&
        Objects.equals(this.duplicateCount, studentRosterUploadSummary.duplicateCount) &&
        Objects.equals(this.rejectedCount, studentRosterUploadSummary.rejectedCount) &&
        Objects.equals(this.errors, studentRosterUploadSummary.errors);
  }

  @Override
  public int hashCode() {
    return Objects.hash(processedCount, addedCount, duplicateCount, rejectedCount, errors);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StudentRosterUploadSummaryDto {\n");
    sb.append("    processedCount: ").append(toIndentedString(processedCount)).append("\n");
    sb.append("    addedCount: ").append(toIndentedString(addedCount)).append("\n");
    sb.append("    duplicateCount: ").append(toIndentedString(duplicateCount)).append("\n");
    sb.append("    rejectedCount: ").append(toIndentedString(rejectedCount)).append("\n");
    sb.append("    errors: ").append(toIndentedString(errors)).append("\n");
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

