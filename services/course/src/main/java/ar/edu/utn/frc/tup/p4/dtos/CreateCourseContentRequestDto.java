package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentTypeDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CreateCourseContentRequestDto
 */

@JsonTypeName("CreateCourseContentRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateCourseContentRequestDto {

  @JsonProperty("type")
  private CourseContentTypeDto type;

  @JsonProperty("title")
  private String title;

  @JsonProperty("course_section_id")
  private UUID courseSectionId;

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

  @JsonProperty("source_content_id")
  private UUID sourceContentId;

  @JsonProperty("repository_token")
  private String repositoryToken;

  @JsonProperty("include_paths")
  @Valid
  private List<String> includePaths = null;

  @JsonProperty("exclude_paths")
  @Valid
  private List<String> excludePaths = null;

  public CreateCourseContentRequestDto type(CourseContentTypeDto type) {
    this.type = type;
    return this;
  }

  /**
   * Get type
   * @return type
  */
  @NotNull @Valid 
  @Schema(name = "type", required = true)
  public CourseContentTypeDto getType() {
    return type;
  }

  public void setType(CourseContentTypeDto type) {
    this.type = type;
  }

  public CreateCourseContentRequestDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Title shown to students.
   * @return title
  */
  @NotNull @Size(min = 1, max = 200) 
  @Schema(name = "title", description = "Title shown to students.", required = true)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public CreateCourseContentRequestDto courseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
    return this;
  }

  /**
   * Section or subsection of the cohort to publish in; omitted for the cohort itself.
   * @return courseSectionId
  */
  @Valid 
  @Schema(name = "course_section_id", description = "Section or subsection of the cohort to publish in; omitted for the cohort itself.", required = false)
  public UUID getCourseSectionId() {
    return courseSectionId;
  }

  public void setCourseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
  }

  public CreateCourseContentRequestDto externalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
    return this;
  }

  /**
   * Required for LINK and VIDEO_EXTERNAL (an absolute http or https URL) and for GITHUB_REPO (https://github.com/{owner}/{repo}, optionally followed by /tree/{ref}).
   * @return externalUrl
  */
  @Size(max = 2048) 
  @Schema(name = "external_url", description = "Required for LINK and VIDEO_EXTERNAL (an absolute http or https URL) and for GITHUB_REPO (https://github.com/{owner}/{repo}, optionally followed by /tree/{ref}).", required = false)
  public String getExternalUrl() {
    return externalUrl;
  }

  public void setExternalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
  }

  public CreateCourseContentRequestDto transcriptUrl(String transcriptUrl) {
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

  public CreateCourseContentRequestDto fileName(String fileName) {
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

  public CreateCourseContentRequestDto contentType(String contentType) {
    this.contentType = contentType;
    return this;
  }

  /**
   * Required for FILE. MIME type, for example application/pdf. Accepted: PDF, DOC, DOCX, XLS, XLSX, PPT, PPTX, CSV, TXT, HTML (text/html), PNG, JPEG and WEBP.
   * @return contentType
  */
  
  @Schema(name = "content_type", description = "Required for FILE. MIME type, for example application/pdf. Accepted: PDF, DOC, DOCX, XLS, XLSX, PPT, PPTX, CSV, TXT, HTML (text/html), PNG, JPEG and WEBP.", required = false)
  public String getContentType() {
    return contentType;
  }

  public void setContentType(String contentType) {
    this.contentType = contentType;
  }

  public CreateCourseContentRequestDto size(Long size) {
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

  public CreateCourseContentRequestDto sourceContentId(UUID sourceContentId) {
    this.sourceContentId = sourceContentId;
    return this;
  }

  /**
   * Optional ID of an existing content to link/reuse file or URL from without uploading new bytes.
   * @return sourceContentId
  */
  @Valid 
  @Schema(name = "source_content_id", description = "Optional ID of an existing content to link/reuse file or URL from without uploading new bytes.", required = false)
  public UUID getSourceContentId() {
    return sourceContentId;
  }

  public void setSourceContentId(UUID sourceContentId) {
    this.sourceContentId = sourceContentId;
  }

  public CreateCourseContentRequestDto repositoryToken(String repositoryToken) {
    this.repositoryToken = repositoryToken;
    return this;
  }

  /**
   * Only for GITHUB_REPO, and only to publish a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.
   * @return repositoryToken
  */
  @Size(max = 255) 
  @Schema(name = "repository_token", description = "Only for GITHUB_REPO, and only to publish a private repository: a GitHub personal access token that can read it. Used for this request and never saved or returned.", required = false)
  public String getRepositoryToken() {
    return repositoryToken;
  }

  public void setRepositoryToken(String repositoryToken) {
    this.repositoryToken = repositoryToken;
  }

  public CreateCourseContentRequestDto includePaths(List<String> includePaths) {
    this.includePaths = includePaths;
    return this;
  }

  public CreateCourseContentRequestDto addIncludePathsItem(String includePathsItem) {
    if (this.includePaths == null) {
      this.includePaths = new ArrayList<>();
    }
    this.includePaths.add(includePathsItem);
    return this;
  }

  /**
   * Only for GITHUB_REPO. Files or folders to publish, from the root of the repository; empty or absent publishes the whole repository.
   * @return includePaths
  */
  @Size(max = 500) 
  @Schema(name = "include_paths", description = "Only for GITHUB_REPO. Files or folders to publish, from the root of the repository; empty or absent publishes the whole repository.", required = false)
  public List<String> getIncludePaths() {
    return includePaths;
  }

  public void setIncludePaths(List<String> includePaths) {
    this.includePaths = includePaths;
  }

  public CreateCourseContentRequestDto excludePaths(List<String> excludePaths) {
    this.excludePaths = excludePaths;
    return this;
  }

  public CreateCourseContentRequestDto addExcludePathsItem(String excludePathsItem) {
    if (this.excludePaths == null) {
      this.excludePaths = new ArrayList<>();
    }
    this.excludePaths.add(excludePathsItem);
    return this;
  }

  /**
   * Only for GITHUB_REPO. Files or folders left out, even inside an included folder.
   * @return excludePaths
  */
  @Size(max = 500) 
  @Schema(name = "exclude_paths", description = "Only for GITHUB_REPO. Files or folders left out, even inside an included folder.", required = false)
  public List<String> getExcludePaths() {
    return excludePaths;
  }

  public void setExcludePaths(List<String> excludePaths) {
    this.excludePaths = excludePaths;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateCourseContentRequestDto createCourseContentRequest = (CreateCourseContentRequestDto) o;
    return Objects.equals(this.type, createCourseContentRequest.type) &&
        Objects.equals(this.title, createCourseContentRequest.title) &&
        Objects.equals(this.courseSectionId, createCourseContentRequest.courseSectionId) &&
        Objects.equals(this.externalUrl, createCourseContentRequest.externalUrl) &&
        Objects.equals(this.transcriptUrl, createCourseContentRequest.transcriptUrl) &&
        Objects.equals(this.fileName, createCourseContentRequest.fileName) &&
        Objects.equals(this.contentType, createCourseContentRequest.contentType) &&
        Objects.equals(this.size, createCourseContentRequest.size) &&
        Objects.equals(this.sourceContentId, createCourseContentRequest.sourceContentId) &&
        Objects.equals(this.repositoryToken, createCourseContentRequest.repositoryToken) &&
        Objects.equals(this.includePaths, createCourseContentRequest.includePaths) &&
        Objects.equals(this.excludePaths, createCourseContentRequest.excludePaths);
  }

  @Override
  public int hashCode() {
    return Objects.hash(type, title, courseSectionId, externalUrl, transcriptUrl, fileName, contentType, size, sourceContentId, repositoryToken, includePaths, excludePaths);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateCourseContentRequestDto {\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    courseSectionId: ").append(toIndentedString(courseSectionId)).append("\n");
    sb.append("    externalUrl: ").append(toIndentedString(externalUrl)).append("\n");
    sb.append("    transcriptUrl: ").append(toIndentedString(transcriptUrl)).append("\n");
    sb.append("    fileName: ").append(toIndentedString(fileName)).append("\n");
    sb.append("    contentType: ").append(toIndentedString(contentType)).append("\n");
    sb.append("    size: ").append(toIndentedString(size)).append("\n");
    sb.append("    sourceContentId: ").append(toIndentedString(sourceContentId)).append("\n");
    sb.append("    repositoryToken: ").append(toIndentedString(repositoryToken)).append("\n");
    sb.append("    includePaths: ").append(toIndentedString(includePaths)).append("\n");
    sb.append("    excludePaths: ").append(toIndentedString(excludePaths)).append("\n");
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

