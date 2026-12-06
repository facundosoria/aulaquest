package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.HashMap;
import java.util.Map;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseParameterConfigurationRequestDto
 */

@JsonTypeName("CourseParameterConfigurationRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseParameterConfigurationRequestDto {

  @JsonProperty("parameters")
  @Valid
  private Map<String, Object> parameters = new HashMap<>();

  public CourseParameterConfigurationRequestDto parameters(Map<String, Object> parameters) {
    this.parameters = parameters;
    return this;
  }

  public CourseParameterConfigurationRequestDto putParametersItem(String key, Object parametersItem) {
    this.parameters.put(key, parametersItem);
    return this;
  }

  /**
   * Values for active COURSE parameters known at runtime, validated by Backoffice. Keys are dynamic and are not restricted to a compiled allowlist.
   * @return parameters
  */
  @NotNull 
  @Schema(name = "parameters", description = "Values for active COURSE parameters known at runtime, validated by Backoffice. Keys are dynamic and are not restricted to a compiled allowlist.", required = true)
  public Map<String, Object> getParameters() {
    return parameters;
  }

  public void setParameters(Map<String, Object> parameters) {
    this.parameters = parameters;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseParameterConfigurationRequestDto courseParameterConfigurationRequest = (CourseParameterConfigurationRequestDto) o;
    return Objects.equals(this.parameters, courseParameterConfigurationRequest.parameters);
  }

  @Override
  public int hashCode() {
    return Objects.hash(parameters);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseParameterConfigurationRequestDto {\n");
    sb.append("    parameters: ").append(toIndentedString(parameters)).append("\n");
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

