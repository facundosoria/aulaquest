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
 * SaveStudentObservationRequestDto
 */

@JsonTypeName("SaveStudentObservationRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SaveStudentObservationRequestDto {

  @JsonProperty("observation")
  private String observation;

  public SaveStudentObservationRequestDto observation(String observation) {
    this.observation = observation;
    return this;
  }

  /**
   * General note about the absences of the student, up to 200 characters; blank removes it.
   * @return observation
  */
  
  @Schema(name = "observation", description = "General note about the absences of the student, up to 200 characters; blank removes it.", required = false)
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
    SaveStudentObservationRequestDto saveStudentObservationRequest = (SaveStudentObservationRequestDto) o;
    return Objects.equals(this.observation, saveStudentObservationRequest.observation);
  }

  @Override
  public int hashCode() {
    return Objects.hash(observation);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SaveStudentObservationRequestDto {\n");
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

