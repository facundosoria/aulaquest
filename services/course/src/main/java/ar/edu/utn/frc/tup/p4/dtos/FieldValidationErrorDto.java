package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorCodeDto;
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
 * FieldValidationErrorDto
 */

@JsonTypeName("FieldValidationError")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class FieldValidationErrorDto {

  @JsonProperty("field")
  private String field;

  @JsonProperty("code")
  private FieldValidationErrorCodeDto code;

  @JsonProperty("params")
  @Valid
  private Map<String, Object> params = new HashMap<>();

  @JsonProperty("message")
  private String message;

  public FieldValidationErrorDto field(String field) {
    this.field = field;
    return this;
  }

  /**
   * Name of the offending field. Body violations use the property name (e.g. email); query and path violations use the method-qualified parameter path (e.g. listCohorts.size). 
   * @return field
  */
  @NotNull 
  @Schema(name = "field", description = "Name of the offending field. Body violations use the property name (e.g. email); query and path violations use the method-qualified parameter path (e.g. listCohorts.size). ", required = true)
  public String getField() {
    return field;
  }

  public void setField(String field) {
    this.field = field;
  }

  public FieldValidationErrorDto code(FieldValidationErrorCodeDto code) {
    this.code = code;
    return this;
  }

  /**
   * Get code
   * @return code
  */
  @NotNull @Valid 
  @Schema(name = "code", required = true)
  public FieldValidationErrorCodeDto getCode() {
    return code;
  }

  public void setCode(FieldValidationErrorCodeDto code) {
    this.code = code;
  }

  public FieldValidationErrorDto params(Map<String, Object> params) {
    this.params = params;
    return this;
  }

  public FieldValidationErrorDto putParamsItem(String key, Object paramsItem) {
    this.params.put(key, paramsItem);
    return this;
  }

  /**
   * Values the frontend interpolates for `code` (min, max, allowed...), with keys in camelCase. Empty object when the code takes none. 
   * @return params
  */
  @NotNull 
  @Schema(name = "params", description = "Values the frontend interpolates for `code` (min, max, allowed...), with keys in camelCase. Empty object when the code takes none. ", required = true)
  public Map<String, Object> getParams() {
    return params;
  }

  public void setParams(Map<String, Object> params) {
    this.params = params;
  }

  public FieldValidationErrorDto message(String message) {
    this.message = message;
    return this;
  }

  /**
   * Legacy human message for this field. Kept for compatibility; use `code` and `params`. 
   * @return message
  */
  
  @Schema(name = "message", description = "Legacy human message for this field. Kept for compatibility; use `code` and `params`. ", required = false)
  public String getMessage() {
    return message;
  }

  public void setMessage(String message) {
    this.message = message;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    FieldValidationErrorDto fieldValidationError = (FieldValidationErrorDto) o;
    return Objects.equals(this.field, fieldValidationError.field) &&
        Objects.equals(this.code, fieldValidationError.code) &&
        Objects.equals(this.params, fieldValidationError.params) &&
        Objects.equals(this.message, fieldValidationError.message);
  }

  @Override
  public int hashCode() {
    return Objects.hash(field, code, params, message);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class FieldValidationErrorDto {\n");
    sb.append("    field: ").append(toIndentedString(field)).append("\n");
    sb.append("    code: ").append(toIndentedString(code)).append("\n");
    sb.append("    params: ").append(toIndentedString(params)).append("\n");
    sb.append("    message: ").append(toIndentedString(message)).append("\n");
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

