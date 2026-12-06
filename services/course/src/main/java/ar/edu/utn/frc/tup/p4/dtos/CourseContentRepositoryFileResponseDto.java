package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonValue;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseContentRepositoryFileResponseDto
 */

@JsonTypeName("CourseContentRepositoryFileResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseContentRepositoryFileResponseDto {

  @JsonProperty("path")
  private String path;

  @JsonProperty("size")
  private Long size;

  @JsonProperty("previewable")
  private Boolean previewable;

  /**
   * Only when previewable is false.
   */
  public enum ReasonEnum {
    TOO_LARGE("TOO_LARGE"),
    
    BINARY("BINARY");

    private String value;

    ReasonEnum(String value) {
      this.value = value;
    }

    @JsonValue
    public String getValue() {
      return value;
    }

    @Override
    public String toString() {
      return String.valueOf(value);
    }

    @JsonCreator
    public static ReasonEnum fromValue(String value) {
      for (ReasonEnum b : ReasonEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("reason")
  private ReasonEnum reason;

  @JsonProperty("content")
  private String content;

  @JsonProperty("html_url")
  private String htmlUrl;

  public CourseContentRepositoryFileResponseDto path(String path) {
    this.path = path;
    return this;
  }

  /**
   * Get path
   * @return path
  */
  @NotNull 
  @Schema(name = "path", required = true)
  public String getPath() {
    return path;
  }

  public void setPath(String path) {
    this.path = path;
  }

  public CourseContentRepositoryFileResponseDto size(Long size) {
    this.size = size;
    return this;
  }

  /**
   * Size in bytes.
   * @return size
  */
  
  @Schema(name = "size", description = "Size in bytes.", required = false)
  public Long getSize() {
    return size;
  }

  public void setSize(Long size) {
    this.size = size;
  }

  public CourseContentRepositoryFileResponseDto previewable(Boolean previewable) {
    this.previewable = previewable;
    return this;
  }

  /**
   * False when the file is shown only on GitHub; content is then absent.
   * @return previewable
  */
  @NotNull 
  @Schema(name = "previewable", description = "False when the file is shown only on GitHub; content is then absent.", required = true)
  public Boolean getPreviewable() {
    return previewable;
  }

  public void setPreviewable(Boolean previewable) {
    this.previewable = previewable;
  }

  public CourseContentRepositoryFileResponseDto reason(ReasonEnum reason) {
    this.reason = reason;
    return this;
  }

  /**
   * Only when previewable is false.
   * @return reason
  */
  
  @Schema(name = "reason", description = "Only when previewable is false.", required = false)
  public ReasonEnum getReason() {
    return reason;
  }

  public void setReason(ReasonEnum reason) {
    this.reason = reason;
  }

  public CourseContentRepositoryFileResponseDto content(String content) {
    this.content = content;
    return this;
  }

  /**
   * Text of the file, UTF-8. Only when previewable is true.
   * @return content
  */
  
  @Schema(name = "content", description = "Text of the file, UTF-8. Only when previewable is true.", required = false)
  public String getContent() {
    return content;
  }

  public void setContent(String content) {
    this.content = content;
  }

  public CourseContentRepositoryFileResponseDto htmlUrl(String htmlUrl) {
    this.htmlUrl = htmlUrl;
    return this;
  }

  /**
   * The file at the pinned commit on GitHub.
   * @return htmlUrl
  */
  @NotNull 
  @Schema(name = "html_url", description = "The file at the pinned commit on GitHub.", required = true)
  public String getHtmlUrl() {
    return htmlUrl;
  }

  public void setHtmlUrl(String htmlUrl) {
    this.htmlUrl = htmlUrl;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseContentRepositoryFileResponseDto courseContentRepositoryFileResponse = (CourseContentRepositoryFileResponseDto) o;
    return Objects.equals(this.path, courseContentRepositoryFileResponse.path) &&
        Objects.equals(this.size, courseContentRepositoryFileResponse.size) &&
        Objects.equals(this.previewable, courseContentRepositoryFileResponse.previewable) &&
        Objects.equals(this.reason, courseContentRepositoryFileResponse.reason) &&
        Objects.equals(this.content, courseContentRepositoryFileResponse.content) &&
        Objects.equals(this.htmlUrl, courseContentRepositoryFileResponse.htmlUrl);
  }

  @Override
  public int hashCode() {
    return Objects.hash(path, size, previewable, reason, content, htmlUrl);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseContentRepositoryFileResponseDto {\n");
    sb.append("    path: ").append(toIndentedString(path)).append("\n");
    sb.append("    size: ").append(toIndentedString(size)).append("\n");
    sb.append("    previewable: ").append(toIndentedString(previewable)).append("\n");
    sb.append("    reason: ").append(toIndentedString(reason)).append("\n");
    sb.append("    content: ").append(toIndentedString(content)).append("\n");
    sb.append("    htmlUrl: ").append(toIndentedString(htmlUrl)).append("\n");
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

