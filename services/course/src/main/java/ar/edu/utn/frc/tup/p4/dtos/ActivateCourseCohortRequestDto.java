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
 * Optional activation options. Omitted fields keep their current value. 
 */

@Schema(name = "ActivateCourseCohortRequest", description = "Optional activation options. Omitted fields keep their current value. ")
@JsonTypeName("ActivateCourseCohortRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ActivateCourseCohortRequestDto {

  @JsonProperty("ai_enabled")
  private Boolean aiEnabled;

  public ActivateCourseCohortRequestDto aiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
    return this;
  }

  /**
   * Whether the cohort uses AI features
   * @return aiEnabled
  */
  
  @Schema(name = "ai_enabled", description = "Whether the cohort uses AI features", required = false)
  public Boolean getAiEnabled() {
    return aiEnabled;
  }

  public void setAiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ActivateCourseCohortRequestDto activateCourseCohortRequest = (ActivateCourseCohortRequestDto) o;
    return Objects.equals(this.aiEnabled, activateCourseCohortRequest.aiEnabled);
  }

  @Override
  public int hashCode() {
    return Objects.hash(aiEnabled);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ActivateCourseCohortRequestDto {\n");
    sb.append("    aiEnabled: ").append(toIndentedString(aiEnabled)).append("\n");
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

