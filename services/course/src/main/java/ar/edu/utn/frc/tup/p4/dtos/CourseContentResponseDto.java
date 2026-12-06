package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentTypeDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseContentResponseDto
 */

@JsonTypeName("CourseContentResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseContentResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("course_section_id")
  private UUID courseSectionId;

  @JsonProperty("type")
  private CourseContentTypeDto type;

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("row_version")
  private Long rowVersion;

  @JsonProperty("external_url")
  private String externalUrl;

  @JsonProperty("repository")
  private CourseContentRepositoryDto repository;

  @JsonProperty("transcript_url")
  private String transcriptUrl;

  @JsonProperty("file_name")
  private String fileName;

  @JsonProperty("content_type")
  private String contentType;

  @JsonProperty("size")
  private Long size;

  /**
   * Gets or Sets status
   */
  public enum StatusEnum {
    PENDING("PENDING"),
    
    READY("READY");

    private String value;

    StatusEnum(String value) {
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
    public static StatusEnum fromValue(String value) {
      for (StatusEnum b : StatusEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("status")
  private StatusEnum status;

  /**
   * Only for an indexable file. Where the file stands in the AI tutor's indexing: PENDING until llm-service answers, then INDEXED or FAILED. Absent for content the tutor does not read. 
   */
  public enum IndexingStatusEnum {
    PENDING("PENDING"),
    
    INDEXED("INDEXED"),
    
    FAILED("FAILED");

    private String value;

    IndexingStatusEnum(String value) {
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
    public static IndexingStatusEnum fromValue(String value) {
      for (IndexingStatusEnum b : IndexingStatusEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("indexing_status")
  private IndexingStatusEnum indexingStatus;

  @JsonProperty("indexing_failure_reason")
  private String indexingFailureReason;

  @JsonProperty("indexing_failure_sub_reason")
  private String indexingFailureSubReason;

  @JsonProperty("indexing_failure_hint")
  private String indexingFailureHint;

  @JsonProperty("created_datetime")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime createdDatetime;

  public CourseContentResponseDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @NotNull @Valid 
  @Schema(name = "id", required = true)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public CourseContentResponseDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @NotNull @Valid 
  @Schema(name = "course_cohort_id", required = true)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public CourseContentResponseDto courseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
    return this;
  }

  /**
   * Get courseSectionId
   * @return courseSectionId
  */
  @Valid 
  @Schema(name = "course_section_id", required = false)
  public UUID getCourseSectionId() {
    return courseSectionId;
  }

  public void setCourseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
  }

  public CourseContentResponseDto type(CourseContentTypeDto type) {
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

  public CourseContentResponseDto title(String title) {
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

  public CourseContentResponseDto description(String description) {
    this.description = description;
    return this;
  }

  /**
   * Optional text the teacher wrote about the content; absent when there is none.
   * @return description
  */
  @Size(max = 2000) 
  @Schema(name = "description", description = "Optional text the teacher wrote about the content; absent when there is none.", required = false)
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public CourseContentResponseDto rowVersion(Long rowVersion) {
    this.rowVersion = rowVersion;
    return this;
  }

  /**
   * Editorial revision. Send it quoted as If-Match when editing; background indexing does not change it and stale revisions answer 412.
   * @return rowVersion
  */
  
  @Schema(name = "row_version", description = "Editorial revision. Send it quoted as If-Match when editing; background indexing does not change it and stale revisions answer 412.", required = false)
  public Long getRowVersion() {
    return rowVersion;
  }

  public void setRowVersion(Long rowVersion) {
    this.rowVersion = rowVersion;
  }

  public CourseContentResponseDto externalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
    return this;
  }

  /**
   * Only for LINK, VIDEO_EXTERNAL and GITHUB_REPO. For GITHUB_REPO it is the permalink of the pinned commit.
   * @return externalUrl
  */
  
  @Schema(name = "external_url", description = "Only for LINK, VIDEO_EXTERNAL and GITHUB_REPO. For GITHUB_REPO it is the permalink of the pinned commit.", required = false)
  public String getExternalUrl() {
    return externalUrl;
  }

  public void setExternalUrl(String externalUrl) {
    this.externalUrl = externalUrl;
  }

  public CourseContentResponseDto repository(CourseContentRepositoryDto repository) {
    this.repository = repository;
    return this;
  }

  /**
   * Get repository
   * @return repository
  */
  @Valid 
  @Schema(name = "repository", required = false)
  public CourseContentRepositoryDto getRepository() {
    return repository;
  }

  public void setRepository(CourseContentRepositoryDto repository) {
    this.repository = repository;
  }

  public CourseContentResponseDto transcriptUrl(String transcriptUrl) {
    this.transcriptUrl = transcriptUrl;
    return this;
  }

  /**
   * Only for VIDEO_EXTERNAL.
   * @return transcriptUrl
  */
  @Size(max = 2048) 
  @Schema(name = "transcript_url", description = "Only for VIDEO_EXTERNAL.", required = false)
  public String getTranscriptUrl() {
    return transcriptUrl;
  }

  public void setTranscriptUrl(String transcriptUrl) {
    this.transcriptUrl = transcriptUrl;
  }

  public CourseContentResponseDto fileName(String fileName) {
    this.fileName = fileName;
    return this;
  }

  /**
   * Only for FILE.
   * @return fileName
  */
  
  @Schema(name = "file_name", description = "Only for FILE.", required = false)
  public String getFileName() {
    return fileName;
  }

  public void setFileName(String fileName) {
    this.fileName = fileName;
  }

  public CourseContentResponseDto contentType(String contentType) {
    this.contentType = contentType;
    return this;
  }

  /**
   * Only for FILE.
   * @return contentType
  */
  
  @Schema(name = "content_type", description = "Only for FILE.", required = false)
  public String getContentType() {
    return contentType;
  }

  public void setContentType(String contentType) {
    this.contentType = contentType;
  }

  public CourseContentResponseDto size(Long size) {
    this.size = size;
    return this;
  }

  /**
   * Only for FILE.
   * @return size
  */
  
  @Schema(name = "size", description = "Only for FILE.", required = false)
  public Long getSize() {
    return size;
  }

  public void setSize(Long size) {
    this.size = size;
  }

  public CourseContentResponseDto status(StatusEnum status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  @NotNull 
  @Schema(name = "status", required = true)
  public StatusEnum getStatus() {
    return status;
  }

  public void setStatus(StatusEnum status) {
    this.status = status;
  }

  public CourseContentResponseDto indexingStatus(IndexingStatusEnum indexingStatus) {
    this.indexingStatus = indexingStatus;
    return this;
  }

  /**
   * Only for an indexable file. Where the file stands in the AI tutor's indexing: PENDING until llm-service answers, then INDEXED or FAILED. Absent for content the tutor does not read. 
   * @return indexingStatus
  */
  
  @Schema(name = "indexing_status", description = "Only for an indexable file. Where the file stands in the AI tutor's indexing: PENDING until llm-service answers, then INDEXED or FAILED. Absent for content the tutor does not read. ", required = false)
  public IndexingStatusEnum getIndexingStatus() {
    return indexingStatus;
  }

  public void setIndexingStatus(IndexingStatusEnum indexingStatus) {
    this.indexingStatus = indexingStatus;
  }

  public CourseContentResponseDto indexingFailureReason(String indexingFailureReason) {
    this.indexingFailureReason = indexingFailureReason;
    return this;
  }

  /**
   * Only when indexing_status is FAILED. Stable code given by llm-service.
   * @return indexingFailureReason
  */
  
  @Schema(name = "indexing_failure_reason", description = "Only when indexing_status is FAILED. Stable code given by llm-service.", required = false)
  public String getIndexingFailureReason() {
    return indexingFailureReason;
  }

  public void setIndexingFailureReason(String indexingFailureReason) {
    this.indexingFailureReason = indexingFailureReason;
  }

  public CourseContentResponseDto indexingFailureSubReason(String indexingFailureSubReason) {
    this.indexingFailureSubReason = indexingFailureSubReason;
    return this;
  }

  /**
   * Only when indexing_status is FAILED and the caller is teaching staff. Stable sub-code that narrows indexing_failure_reason. 
   * @return indexingFailureSubReason
  */
  @Size(max = 64) 
  @Schema(name = "indexing_failure_sub_reason", description = "Only when indexing_status is FAILED and the caller is teaching staff. Stable sub-code that narrows indexing_failure_reason. ", required = false)
  public String getIndexingFailureSubReason() {
    return indexingFailureSubReason;
  }

  public void setIndexingFailureSubReason(String indexingFailureSubReason) {
    this.indexingFailureSubReason = indexingFailureSubReason;
  }

  public CourseContentResponseDto indexingFailureHint(String indexingFailureHint) {
    this.indexingFailureHint = indexingFailureHint;
    return this;
  }

  /**
   * Only when indexing_status is FAILED and the caller is teaching staff. Human-readable hint on how to fix the failure. 
   * @return indexingFailureHint
  */
  @Size(max = 500) 
  @Schema(name = "indexing_failure_hint", description = "Only when indexing_status is FAILED and the caller is teaching staff. Human-readable hint on how to fix the failure. ", required = false)
  public String getIndexingFailureHint() {
    return indexingFailureHint;
  }

  public void setIndexingFailureHint(String indexingFailureHint) {
    this.indexingFailureHint = indexingFailureHint;
  }

  public CourseContentResponseDto createdDatetime(OffsetDateTime createdDatetime) {
    this.createdDatetime = createdDatetime;
    return this;
  }

  /**
   * Get createdDatetime
   * @return createdDatetime
  */
  @NotNull @Valid 
  @Schema(name = "created_datetime", required = true)
  public OffsetDateTime getCreatedDatetime() {
    return createdDatetime;
  }

  public void setCreatedDatetime(OffsetDateTime createdDatetime) {
    this.createdDatetime = createdDatetime;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseContentResponseDto courseContentResponse = (CourseContentResponseDto) o;
    return Objects.equals(this.id, courseContentResponse.id) &&
        Objects.equals(this.courseCohortId, courseContentResponse.courseCohortId) &&
        Objects.equals(this.courseSectionId, courseContentResponse.courseSectionId) &&
        Objects.equals(this.type, courseContentResponse.type) &&
        Objects.equals(this.title, courseContentResponse.title) &&
        Objects.equals(this.description, courseContentResponse.description) &&
        Objects.equals(this.rowVersion, courseContentResponse.rowVersion) &&
        Objects.equals(this.externalUrl, courseContentResponse.externalUrl) &&
        Objects.equals(this.repository, courseContentResponse.repository) &&
        Objects.equals(this.transcriptUrl, courseContentResponse.transcriptUrl) &&
        Objects.equals(this.fileName, courseContentResponse.fileName) &&
        Objects.equals(this.contentType, courseContentResponse.contentType) &&
        Objects.equals(this.size, courseContentResponse.size) &&
        Objects.equals(this.status, courseContentResponse.status) &&
        Objects.equals(this.indexingStatus, courseContentResponse.indexingStatus) &&
        Objects.equals(this.indexingFailureReason, courseContentResponse.indexingFailureReason) &&
        Objects.equals(this.indexingFailureSubReason, courseContentResponse.indexingFailureSubReason) &&
        Objects.equals(this.indexingFailureHint, courseContentResponse.indexingFailureHint) &&
        Objects.equals(this.createdDatetime, courseContentResponse.createdDatetime);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseCohortId, courseSectionId, type, title, description, rowVersion, externalUrl, repository, transcriptUrl, fileName, contentType, size, status, indexingStatus, indexingFailureReason, indexingFailureSubReason, indexingFailureHint, createdDatetime);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseContentResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    courseSectionId: ").append(toIndentedString(courseSectionId)).append("\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    rowVersion: ").append(toIndentedString(rowVersion)).append("\n");
    sb.append("    externalUrl: ").append(toIndentedString(externalUrl)).append("\n");
    sb.append("    repository: ").append(toIndentedString(repository)).append("\n");
    sb.append("    transcriptUrl: ").append(toIndentedString(transcriptUrl)).append("\n");
    sb.append("    fileName: ").append(toIndentedString(fileName)).append("\n");
    sb.append("    contentType: ").append(toIndentedString(contentType)).append("\n");
    sb.append("    size: ").append(toIndentedString(size)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    indexingStatus: ").append(toIndentedString(indexingStatus)).append("\n");
    sb.append("    indexingFailureReason: ").append(toIndentedString(indexingFailureReason)).append("\n");
    sb.append("    indexingFailureSubReason: ").append(toIndentedString(indexingFailureSubReason)).append("\n");
    sb.append("    indexingFailureHint: ").append(toIndentedString(indexingFailureHint)).append("\n");
    sb.append("    createdDatetime: ").append(toIndentedString(createdDatetime)).append("\n");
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

