package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.MaterialPublicationStatusDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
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
 * One activity or material of a cohort section, for service consumers. The access URL is signed, expires, and is only present for published material. 
 */

@Schema(name = "MaterialBatchItemResponse", description = "One activity or material of a cohort section, for service consumers. The access URL is signed, expires, and is only present for published material. ")
@JsonTypeName("MaterialBatchItemResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class MaterialBatchItemResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("title")
  private String title;

  @JsonProperty("type")
  private ActivityTypeDto type;

  @JsonProperty("publication_status")
  private MaterialPublicationStatusDto publicationStatus;

  @JsonProperty("access_url")
  private String accessUrl;

  @JsonProperty("access_url_expires_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime accessUrlExpiresAt;

  @JsonProperty("order_index")
  private Integer orderIndex;

  @JsonProperty("course_section_id")
  private UUID courseSectionId;

  public MaterialBatchItemResponseDto id(UUID id) {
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

  public MaterialBatchItemResponseDto title(String title) {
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

  public MaterialBatchItemResponseDto type(ActivityTypeDto type) {
    this.type = type;
    return this;
  }

  /**
   * Get type
   * @return type
  */
  @NotNull @Valid 
  @Schema(name = "type", required = true)
  public ActivityTypeDto getType() {
    return type;
  }

  public void setType(ActivityTypeDto type) {
    this.type = type;
  }

  public MaterialBatchItemResponseDto publicationStatus(MaterialPublicationStatusDto publicationStatus) {
    this.publicationStatus = publicationStatus;
    return this;
  }

  /**
   * Get publicationStatus
   * @return publicationStatus
  */
  @NotNull @Valid 
  @Schema(name = "publication_status", required = true)
  public MaterialPublicationStatusDto getPublicationStatus() {
    return publicationStatus;
  }

  public void setPublicationStatus(MaterialPublicationStatusDto publicationStatus) {
    this.publicationStatus = publicationStatus;
  }

  public MaterialBatchItemResponseDto accessUrl(String accessUrl) {
    this.accessUrl = accessUrl;
    return this;
  }

  /**
   * Signed URL to read the resource; absent when not published.
   * @return accessUrl
  */
  
  @Schema(name = "access_url", description = "Signed URL to read the resource; absent when not published.", required = false)
  public String getAccessUrl() {
    return accessUrl;
  }

  public void setAccessUrl(String accessUrl) {
    this.accessUrl = accessUrl;
  }

  public MaterialBatchItemResponseDto accessUrlExpiresAt(OffsetDateTime accessUrlExpiresAt) {
    this.accessUrlExpiresAt = accessUrlExpiresAt;
    return this;
  }

  /**
   * Expiration of the signed URL; absent when there is no URL.
   * @return accessUrlExpiresAt
  */
  @Valid 
  @Schema(name = "access_url_expires_at", description = "Expiration of the signed URL; absent when there is no URL.", required = false)
  public OffsetDateTime getAccessUrlExpiresAt() {
    return accessUrlExpiresAt;
  }

  public void setAccessUrlExpiresAt(OffsetDateTime accessUrlExpiresAt) {
    this.accessUrlExpiresAt = accessUrlExpiresAt;
  }

  public MaterialBatchItemResponseDto orderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
    return this;
  }

  /**
   * Zero-based position of the activity inside its section; absent for materials.
   * @return orderIndex
  */
  
  @Schema(name = "order_index", description = "Zero-based position of the activity inside its section; absent for materials.", required = false)
  public Integer getOrderIndex() {
    return orderIndex;
  }

  public void setOrderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
  }

  public MaterialBatchItemResponseDto courseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
    return this;
  }

  /**
   * Identifier of the course section the item belongs to.
   * @return courseSectionId
  */
  @Valid 
  @Schema(name = "course_section_id", description = "Identifier of the course section the item belongs to.", required = false)
  public UUID getCourseSectionId() {
    return courseSectionId;
  }

  public void setCourseSectionId(UUID courseSectionId) {
    this.courseSectionId = courseSectionId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    MaterialBatchItemResponseDto materialBatchItemResponse = (MaterialBatchItemResponseDto) o;
    return Objects.equals(this.id, materialBatchItemResponse.id) &&
        Objects.equals(this.title, materialBatchItemResponse.title) &&
        Objects.equals(this.type, materialBatchItemResponse.type) &&
        Objects.equals(this.publicationStatus, materialBatchItemResponse.publicationStatus) &&
        Objects.equals(this.accessUrl, materialBatchItemResponse.accessUrl) &&
        Objects.equals(this.accessUrlExpiresAt, materialBatchItemResponse.accessUrlExpiresAt) &&
        Objects.equals(this.orderIndex, materialBatchItemResponse.orderIndex) &&
        Objects.equals(this.courseSectionId, materialBatchItemResponse.courseSectionId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, title, type, publicationStatus, accessUrl, accessUrlExpiresAt, orderIndex, courseSectionId);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class MaterialBatchItemResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    publicationStatus: ").append(toIndentedString(publicationStatus)).append("\n");
    sb.append("    accessUrl: ").append(toIndentedString(accessUrl)).append("\n");
    sb.append("    accessUrlExpiresAt: ").append(toIndentedString(accessUrlExpiresAt)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    courseSectionId: ").append(toIndentedString(courseSectionId)).append("\n");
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

