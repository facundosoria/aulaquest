package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceRecordInputDto;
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
 * SaveAttendanceRecordsRequestDto
 */

@JsonTypeName("SaveAttendanceRecordsRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SaveAttendanceRecordsRequestDto {

  @JsonProperty("records")
  @Valid
  private List<AttendanceRecordInputDto> records = new ArrayList<>();

  public SaveAttendanceRecordsRequestDto records(List<AttendanceRecordInputDto> records) {
    this.records = records;
    return this;
  }

  public SaveAttendanceRecordsRequestDto addRecordsItem(AttendanceRecordInputDto recordsItem) {
    this.records.add(recordsItem);
    return this;
  }

  /**
   * Get records
   * @return records
  */
  @NotNull @Valid 
  @Schema(name = "records", required = true)
  public List<AttendanceRecordInputDto> getRecords() {
    return records;
  }

  public void setRecords(List<AttendanceRecordInputDto> records) {
    this.records = records;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SaveAttendanceRecordsRequestDto saveAttendanceRecordsRequest = (SaveAttendanceRecordsRequestDto) o;
    return Objects.equals(this.records, saveAttendanceRecordsRequest.records);
  }

  @Override
  public int hashCode() {
    return Objects.hash(records);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SaveAttendanceRecordsRequestDto {\n");
    sb.append("    records: ").append(toIndentedString(records)).append("\n");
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

