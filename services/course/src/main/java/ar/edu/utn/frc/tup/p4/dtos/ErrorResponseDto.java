package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * RFC 9457 problem details, served as application/problem+json. Clients branch on &#x60;code&#x60;, the stable identifier, never on the HTTP status, the title or &#x60;type&#x60;.
 */

@Schema(name = "ErrorResponse", description = "RFC 9457 problem details, served as application/problem+json. Clients branch on `code`, the stable identifier, never on the HTTP status, the title or `type`.")
@JsonTypeName("ErrorResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ErrorResponseDto {

  @JsonProperty("type")
  private URI type;

  @JsonProperty("title")
  private String title;

  @JsonProperty("status")
  private Integer status;

  @JsonProperty("detail")
  private String detail;

  @JsonProperty("instance")
  private URI instance;

  @JsonProperty("request_id")
  private String requestId;

  @JsonProperty("code")
  private CourseErrorCodeDto code;

  @JsonProperty("params")
  @Valid
  private Map<String, Object> params = new HashMap<>();

  @JsonProperty("message")
  private String message;

  @JsonProperty("errors")
  @Valid
  private List<FieldValidationErrorDto> errors = new ArrayList<>();

  @JsonProperty("timestamp")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime timestamp;

  public ErrorResponseDto type(URI type) {
    this.type = type;
    return this;
  }

  /**
   * RFC 9457 problem type. Kept for compatibility (it may be about:blank) but it is no longer the identifier a client branches on. Use `code`. 
   * @return type
  */
  @NotNull @Valid 
  @Schema(name = "type", description = "RFC 9457 problem type. Kept for compatibility (it may be about:blank) but it is no longer the identifier a client branches on. Use `code`. ", required = true)
  public URI getType() {
    return type;
  }

  public void setType(URI type) {
    this.type = type;
  }

  public ErrorResponseDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Get title
   * @return title
  */
  @NotNull 
  @Schema(name = "title", required = true)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public ErrorResponseDto status(Integer status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @NotNull 
  @Schema(name = "status", required = true)
  public Integer getStatus() {
    return status;
  }

  public void setStatus(Integer status) {
    this.status = status;
  }

  public ErrorResponseDto detail(String detail) {
    this.detail = detail;
    return this;
  }

  /**
   * Human-readable explanation specific to this occurrence. The frontend only shows it when it does not know `code`. It must not leak internal data (environment names, stack traces, internal UUIDs, class names). 
   * @return detail
  */
  @NotNull 
  @Schema(name = "detail", description = "Human-readable explanation specific to this occurrence. The frontend only shows it when it does not know `code`. It must not leak internal data (environment names, stack traces, internal UUIDs, class names). ", required = true)
  public String getDetail() {
    return detail;
  }

  public void setDetail(String detail) {
    this.detail = detail;
  }

  public ErrorResponseDto instance(URI instance) {
    this.instance = instance;
    return this;
  }

  /**
   * Get instance
   * @return instance
  */
  @Valid 
  @Schema(name = "instance", required = false)
  public URI getInstance() {
    return instance;
  }

  public void setInstance(URI instance) {
    this.instance = instance;
  }

  public ErrorResponseDto requestId(String requestId) {
    this.requestId = requestId;
    return this;
  }

  /**
   * The X-Request-Id the API Gateway sent, echoed for tracing.
   * @return requestId
  */
  
  @Schema(name = "request_id", description = "The X-Request-Id the API Gateway sent, echoed for tracing.", required = false)
  public String getRequestId() {
    return requestId;
  }

  public void setRequestId(String requestId) {
    this.requestId = requestId;
  }

  public ErrorResponseDto code(CourseErrorCodeDto code) {
    this.code = code;
    return this;
  }

  /**
   * Get code
   * @return code
  */
  @NotNull @Valid 
  @Schema(name = "code", required = true)
  public CourseErrorCodeDto getCode() {
    return code;
  }

  public void setCode(CourseErrorCodeDto code) {
    this.code = code;
  }

  public ErrorResponseDto params(Map<String, Object> params) {
    this.params = params;
    return this;
  }

  public ErrorResponseDto putParamsItem(String key, Object paramsItem) {
    this.params.put(key, paramsItem);
    return this;
  }

  /**
   * Values the frontend interpolates in the message for `code`, with keys in camelCase. Never concatenated into `detail`. Empty object when the code takes no variables. 
   * @return params
  */
  @NotNull 
  @Schema(name = "params", description = "Values the frontend interpolates in the message for `code`, with keys in camelCase. Never concatenated into `detail`. Empty object when the code takes no variables. ", required = true)
  public Map<String, Object> getParams() {
    return params;
  }

  public void setParams(Map<String, Object> params) {
    this.params = params;
  }

  public ErrorResponseDto message(String message) {
    this.message = message;
    return this;
  }

  /**
   * Legacy human message. Kept for compatibility; use `detail`.
   * @return message
  */
  
  @Schema(name = "message", description = "Legacy human message. Kept for compatibility; use `detail`.", required = false)
  public String getMessage() {
    return message;
  }

  public void setMessage(String message) {
    this.message = message;
  }

  public ErrorResponseDto errors(List<FieldValidationErrorDto> errors) {
    this.errors = errors;
    return this;
  }

  public ErrorResponseDto addErrorsItem(FieldValidationErrorDto errorsItem) {
    this.errors.add(errorsItem);
    return this;
  }

  /**
   * Per-field violations, one entry per invalid field and sorted by field. Empty when the failure is not a payload validation failure. 
   * @return errors
  */
  @NotNull @Valid 
  @Schema(name = "errors", description = "Per-field violations, one entry per invalid field and sorted by field. Empty when the failure is not a payload validation failure. ", required = true)
  public List<FieldValidationErrorDto> getErrors() {
    return errors;
  }

  public void setErrors(List<FieldValidationErrorDto> errors) {
    this.errors = errors;
  }

  public ErrorResponseDto timestamp(OffsetDateTime timestamp) {
    this.timestamp = timestamp;
    return this;
  }

  /**
   * Instant the failure happened, ISO-8601 in UTC with an explicit zone (e.g. 2026-10-12T15:04:05Z). Never a local date without a zone. 
   * @return timestamp
  */
  @NotNull @Valid 
  @Schema(name = "timestamp", description = "Instant the failure happened, ISO-8601 in UTC with an explicit zone (e.g. 2026-10-12T15:04:05Z). Never a local date without a zone. ", required = true)
  public OffsetDateTime getTimestamp() {
    return timestamp;
  }

  public void setTimestamp(OffsetDateTime timestamp) {
    this.timestamp = timestamp;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ErrorResponseDto errorResponse = (ErrorResponseDto) o;
    return Objects.equals(this.type, errorResponse.type) &&
        Objects.equals(this.title, errorResponse.title) &&
        Objects.equals(this.status, errorResponse.status) &&
        Objects.equals(this.detail, errorResponse.detail) &&
        Objects.equals(this.instance, errorResponse.instance) &&
        Objects.equals(this.requestId, errorResponse.requestId) &&
        Objects.equals(this.code, errorResponse.code) &&
        Objects.equals(this.params, errorResponse.params) &&
        Objects.equals(this.message, errorResponse.message) &&
        Objects.equals(this.errors, errorResponse.errors) &&
        Objects.equals(this.timestamp, errorResponse.timestamp);
  }

  @Override
  public int hashCode() {
    return Objects.hash(type, title, status, detail, instance, requestId, code, params, message, errors, timestamp);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ErrorResponseDto {\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    detail: ").append(toIndentedString(detail)).append("\n");
    sb.append("    instance: ").append(toIndentedString(instance)).append("\n");
    sb.append("    requestId: ").append(toIndentedString(requestId)).append("\n");
    sb.append("    code: ").append(toIndentedString(code)).append("\n");
    sb.append("    params: ").append(toIndentedString(params)).append("\n");
    sb.append("    message: ").append(toIndentedString(message)).append("\n");
    sb.append("    errors: ").append(toIndentedString(errors)).append("\n");
    sb.append("    timestamp: ").append(toIndentedString(timestamp)).append("\n");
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

