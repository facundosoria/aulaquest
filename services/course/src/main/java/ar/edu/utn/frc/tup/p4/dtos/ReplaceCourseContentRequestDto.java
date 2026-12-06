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
 * ReplaceCourseContentRequestDto
 */

@JsonTypeName("ReplaceCourseContentRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ReplaceCourseContentRequestDto {

  @JsonProperty("title")
  private String title;

  @JsonProperty("external_url")
  private String externalUrl;

  @JsonProperty("transcript_url")
  private String transcriptUrl;

  @JsonProperty("file_name")
  private String fileName;

  @JsonProperty("content_type")
  private String contentType;

  @JsonProperty("size")
  private Long size;

  public ReplaceCourseContentRequestDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Optional new title shown to students.
   * @return title
  */
  @Size(min = 1, max = 200) 
  @Schema(name = "title", description = "Optional new title shown to students.", required = false)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public ReplaceCourseContentRequestDto externalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
    return this;
  }

  /**
   * Required for LINK and VIDEO_EXTERNAL (an absolute http or https URL).
   * @return externalUrl
  */
  @Size(max = 2048) 
  @Schema(name = "external_url", description = "Required for LINK and VIDEO_EXTERNAL (an absolute http or https URL).", required = false)
  public String getExternalUrl() {
    return externalUrl;
  }

  public void setExternalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
  }

  public ReplaceCourseContentRequestDto transcriptUrl(String transcriptUrl) {
    this.transcriptUrl = transcriptUrl;
    return this;
  }

  /**
   * Optional URL of the video transcript. Only for VIDEO_EXTERNAL.
   * @return transcriptUrl
  */
  @Size(max = 2048) 
  @Schema(name = "transcript_url", description = "Optional URL of the video transcript. Only for VIDEO_EXTERNAL.", required = false)
  public String getTranscriptUrl() {
    return transcriptUrl;
  }

  public void setTranscriptUrl(String transcriptUrl) {
    this.transcriptUrl = transcriptUrl;
  }

  public ReplaceCourseContentRequestDto fileName(String fileName) {
    this.fileName = fileName;
    return this;
  }

  /**
   * Required for FILE. Original name; its extension must match content_type.
   * @return fileName
  */
  @Size(max = 255) 
  @Schema(name = "file_name", description = "Required for FILE. Original name; its extension must match content_type.", required = false)
  public String getFileName() {
    return fileName;
  }

  public void setFileName(String fileName) {
    this.fileName = fileName;
  }

  public ReplaceCourseContentRequestDto contentType(String contentType) {
    this.contentType = contentType;
    return this;
  }

  /**
   * Required for FILE. MIME type, for example application/pdf.
   * @return contentType
  */
  
  @Schema(name = "content_type", description = "Required for FILE. MIME type, for example application/pdf.", required = false)
  public String getContentType() {
    return contentType;
  }

  public void setContentType(String contentType) {
    this.contentType = contentType;
  }

  public ReplaceCourseContentRequestDto size(Long size) {
    this.size = size;
    return this;
  }

  /**
   * Required for FILE. Size in bytes, at most 20 MB.
   * minimum: 1
   * @return size
  */
  @Min(1L) 
  @Schema(name = "size", description = "Required for FILE. Size in bytes, at most 20 MB.", required = false)
  public Long getSize() {
    return size;
  }

  public void setSize(Long size) {
    this.size = size;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ReplaceCourseContentRequestDto replaceCourseContentRequest = (ReplaceCourseContentRequestDto) o;
    return Objects.equals(this.title, replaceCourseContentRequest.title) &&
        Objects.equals(this.externalUrl, replaceCourseContentRequest.externalUrl) &&
        Objects.equals(this.transcriptUrl, replaceCourseContentRequest.transcriptUrl) &&
        Objects.equals(this.fileName, replaceCourseContentRequest.fileName) &&
        Objects.equals(this.contentType, replaceCourseContentRequest.contentType) &&
        Objects.equals(this.size, replaceCourseContentRequest.size);
  }

  @Override
  public int hashCode() {
    return Objects.hash(title, externalUrl, transcriptUrl, fileName, contentType, size);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ReplaceCourseContentRequestDto {\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    externalUrl: ").append(toIndentedString(externalUrl)).append("\n");
    sb.append("    transcriptUrl: ").append(toIndentedString(transcriptUrl)).append("\n");
    sb.append("    fileName: ").append(toIndentedString(fileName)).append("\n");
    sb.append("    contentType: ").append(toIndentedString(contentType)).append("\n");
    sb.append("    size: ").append(toIndentedString(size)).append("\n");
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

