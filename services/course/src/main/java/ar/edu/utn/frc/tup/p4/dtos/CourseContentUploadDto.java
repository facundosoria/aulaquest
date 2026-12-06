package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseContentUploadDto
 */

@JsonTypeName("CourseContentUpload")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseContentUploadDto {

  @JsonProperty("upload_url")
  private String uploadUrl;

  @JsonProperty("content_type")
  private String contentType;

  @JsonProperty("expires_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime expiresAt;

  public CourseContentUploadDto uploadUrl(String uploadUrl) {
    this.uploadUrl = uploadUrl;
    return this;
  }

  /**
   * Signed URL to PUT the bytes to, directly to the object storage.
   * @return uploadUrl
  */
  @NotNull 
  @Schema(name = "upload_url", description = "Signed URL to PUT the bytes to, directly to the object storage.", required = true)
  public String getUploadUrl() {
    return uploadUrl;
  }

  public void setUploadUrl(String uploadUrl) {
    this.uploadUrl = uploadUrl;
  }

  public CourseContentUploadDto contentType(String contentType) {
    this.contentType = contentType;
    return this;
  }

  /**
   * The exact Content-Type header the PUT must send.
   * @return contentType
  */
  @NotNull 
  @Schema(name = "content_type", description = "The exact Content-Type header the PUT must send.", required = true)
  public String getContentType() {
    return contentType;
  }

  public void setContentType(String contentType) {
    this.contentType = contentType;
  }

  public CourseContentUploadDto expiresAt(OffsetDateTime expiresAt) {
    this.expiresAt = expiresAt;
    return this;
  }

  /**
   * Get expiresAt
   * @return expiresAt
  */
  @NotNull @Valid 
  @Schema(name = "expires_at", required = true)
  public OffsetDateTime getExpiresAt() {
    return expiresAt;
  }

  public void setExpiresAt(OffsetDateTime expiresAt) {
    this.expiresAt = expiresAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseContentUploadDto courseContentUpload = (CourseContentUploadDto) o;
    return Objects.equals(this.uploadUrl, courseContentUpload.uploadUrl) &&
        Objects.equals(this.contentType, courseContentUpload.contentType) &&
        Objects.equals(this.expiresAt, courseContentUpload.expiresAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(uploadUrl, contentType, expiresAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseContentUploadDto {\n");
    sb.append("    uploadUrl: ").append(toIndentedString(uploadUrl)).append("\n");
    sb.append("    contentType: ").append(toIndentedString(contentType)).append("\n");
    sb.append("    expiresAt: ").append(toIndentedString(expiresAt)).append("\n");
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

