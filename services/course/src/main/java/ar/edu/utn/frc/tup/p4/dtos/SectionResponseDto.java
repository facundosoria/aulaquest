package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SectionAccessStateDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionCompletionPrerequisiteDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsResponseDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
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
 * SectionResponseDto
 */

@JsonTypeName("SectionResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionResponseDto {

  @JsonProperty("is_completed")
  private Boolean isCompleted;

  @JsonProperty("access_state")
  private SectionAccessStateDto accessState;

  @JsonProperty("is_completion_prerequisite")
  private Boolean isCompletionPrerequisite;

  @JsonProperty("blocked_by")
  @Valid
  private List<SectionCompletionPrerequisiteDto> blockedBy = null;

  @JsonProperty("settings")
  private SectionSettingsResponseDto settings;

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("parent_section_id")
  private UUID parentSectionId;

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("order_index")
  private Integer orderIndex;

  @JsonProperty("is_visible")
  private Boolean isVisible;

  @JsonProperty("is_active")
  private Boolean isActive;

  @JsonProperty("active_activity_count")
  private Long activeActivityCount;

  @JsonProperty("created_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime createdAt;

  @JsonProperty("updated_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime updatedAt;

  public SectionResponseDto isCompleted(Boolean isCompleted) {
    this.isCompleted = isCompleted;
    return this;
  }

  /**
   * Whether the authenticated student has manually marked this section or subsection as completed. Always false for staff and service views.
   * @return isCompleted
  */
  
  @Schema(name = "is_completed", description = "Whether the authenticated student has manually marked this section or subsection as completed. Always false for staff and service views.", required = false)
  public Boolean getIsCompleted() {
    return isCompleted;
  }

  public void setIsCompleted(Boolean isCompleted) {
    this.isCompleted = isCompleted;
  }

  public SectionResponseDto accessState(SectionAccessStateDto accessState) {
    this.accessState = accessState;
    return this;
  }

  /**
   * Get accessState
   * @return accessState
  */
  @Valid 
  @Schema(name = "access_state", required = false)
  public SectionAccessStateDto getAccessState() {
    return accessState;
  }

  public void setAccessState(SectionAccessStateDto accessState) {
    this.accessState = accessState;
  }

  public SectionResponseDto isCompletionPrerequisite(Boolean isCompletionPrerequisite) {
    this.isCompletionPrerequisite = isCompletionPrerequisite;
    return this;
  }

  /**
   * Whether this visible section is a SECTION_COMPLETED prerequisite for another visible section in the cohort. Calculated only for the authenticated student.
   * @return isCompletionPrerequisite
  */
  
  @Schema(name = "is_completion_prerequisite", description = "Whether this visible section is a SECTION_COMPLETED prerequisite for another visible section in the cohort. Calculated only for the authenticated student.", required = false)
  public Boolean getIsCompletionPrerequisite() {
    return isCompletionPrerequisite;
  }

  public void setIsCompletionPrerequisite(Boolean isCompletionPrerequisite) {
    this.isCompletionPrerequisite = isCompletionPrerequisite;
  }

  public SectionResponseDto blockedBy(List<SectionCompletionPrerequisiteDto> blockedBy) {
    this.blockedBy = blockedBy;
    return this;
  }

  public SectionResponseDto addBlockedByItem(SectionCompletionPrerequisiteDto blockedByItem) {
    if (this.blockedBy == null) {
      this.blockedBy = new ArrayList<>();
    }
    this.blockedBy.add(blockedByItem);
    return this;
  }

  /**
   * Safe visible section-completion prerequisites that currently explain a LOCKED state. Empty when no completion-based lock applies.
   * @return blockedBy
  */
  @Valid 
  @Schema(name = "blocked_by", description = "Safe visible section-completion prerequisites that currently explain a LOCKED state. Empty when no completion-based lock applies.", required = false)
  public List<SectionCompletionPrerequisiteDto> getBlockedBy() {
    return blockedBy;
  }

  public void setBlockedBy(List<SectionCompletionPrerequisiteDto> blockedBy) {
    this.blockedBy = blockedBy;
  }

  public SectionResponseDto settings(SectionSettingsResponseDto settings) {
    this.settings = settings;
    return this;
  }

  /**
   * Get settings
   * @return settings
  */
  @Valid 
  @Schema(name = "settings", required = false)
  public SectionSettingsResponseDto getSettings() {
    return settings;
  }

  public void setSettings(SectionSettingsResponseDto settings) {
    this.settings = settings;
  }

  public SectionResponseDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @Valid 
  @Schema(name = "id", required = false)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public SectionResponseDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @Valid 
  @Schema(name = "course_cohort_id", required = false)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public SectionResponseDto parentSectionId(UUID parentSectionId) {
    this.parentSectionId = parentSectionId;
    return this;
  }

  /**
   * The parent section when this item is a subsection; null for a top-level section.
   * @return parentSectionId
  */
  @Valid 
  @Schema(name = "parent_section_id", description = "The parent section when this item is a subsection; null for a top-level section.", required = false)
  public UUID getParentSectionId() {
    return parentSectionId;
  }

  public void setParentSectionId(UUID parentSectionId) {
    this.parentSectionId = parentSectionId;
  }

  public SectionResponseDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Get title
   * @return title
  */
  
  @Schema(name = "title", required = false)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public SectionResponseDto description(String description) {
    this.description = description;
    return this;
  }

  /**
   * Get description
   * @return description
  */
  
  @Schema(name = "description", required = false)
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public SectionResponseDto orderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
    return this;
  }

  /**
   * Get orderIndex
   * @return orderIndex
  */
  
  @Schema(name = "order_index", required = false)
  public Integer getOrderIndex() {
    return orderIndex;
  }

  public void setOrderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
  }

  public SectionResponseDto isVisible(Boolean isVisible) {
    this.isVisible = isVisible;
    return this;
  }

  /**
   * Get isVisible
   * @return isVisible
  */
  
  @Schema(name = "is_visible", required = false)
  public Boolean getIsVisible() {
    return isVisible;
  }

  public void setIsVisible(Boolean isVisible) {
    this.isVisible = isVisible;
  }

  public SectionResponseDto isActive(Boolean isActive) {
    this.isActive = isActive;
    return this;
  }

  /**
   * Get isActive
   * @return isActive
  */
  
  @Schema(name = "is_active", required = false)
  public Boolean getIsActive() {
    return isActive;
  }

  public void setIsActive(Boolean isActive) {
    this.isActive = isActive;
  }

  public SectionResponseDto activeActivityCount(Long activeActivityCount) {
    this.activeActivityCount = activeActivityCount;
    return this;
  }

  /**
   * Get activeActivityCount
   * @return activeActivityCount
  */
  
  @Schema(name = "active_activity_count", required = false)
  public Long getActiveActivityCount() {
    return activeActivityCount;
  }

  public void setActiveActivityCount(Long activeActivityCount) {
    this.activeActivityCount = activeActivityCount;
  }

  public SectionResponseDto createdAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
    return this;
  }

  /**
   * Get createdAt
   * @return createdAt
  */
  @Valid 
  @Schema(name = "created_at", required = false)
  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
  }

  public SectionResponseDto updatedAt(OffsetDateTime updatedAt) {
    this.updatedAt = updatedAt;
    return this;
  }

  /**
   * Get updatedAt
   * @return updatedAt
  */
  @Valid 
  @Schema(name = "updated_at", required = false)
  public OffsetDateTime getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(OffsetDateTime updatedAt) {
    this.updatedAt = updatedAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionResponseDto sectionResponse = (SectionResponseDto) o;
    return Objects.equals(this.isCompleted, sectionResponse.isCompleted) &&
        Objects.equals(this.accessState, sectionResponse.accessState) &&
        Objects.equals(this.isCompletionPrerequisite, sectionResponse.isCompletionPrerequisite) &&
        Objects.equals(this.blockedBy, sectionResponse.blockedBy) &&
        Objects.equals(this.settings, sectionResponse.settings) &&
        Objects.equals(this.id, sectionResponse.id) &&
        Objects.equals(this.courseCohortId, sectionResponse.courseCohortId) &&
        Objects.equals(this.parentSectionId, sectionResponse.parentSectionId) &&
        Objects.equals(this.title, sectionResponse.title) &&
        Objects.equals(this.description, sectionResponse.description) &&
        Objects.equals(this.orderIndex, sectionResponse.orderIndex) &&
        Objects.equals(this.isVisible, sectionResponse.isVisible) &&
        Objects.equals(this.isActive, sectionResponse.isActive) &&
        Objects.equals(this.activeActivityCount, sectionResponse.activeActivityCount) &&
        Objects.equals(this.createdAt, sectionResponse.createdAt) &&
        Objects.equals(this.updatedAt, sectionResponse.updatedAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(isCompleted, accessState, isCompletionPrerequisite, blockedBy, settings, id, courseCohortId, parentSectionId, title, description, orderIndex, isVisible, isActive, activeActivityCount, createdAt, updatedAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionResponseDto {\n");
    sb.append("    isCompleted: ").append(toIndentedString(isCompleted)).append("\n");
    sb.append("    accessState: ").append(toIndentedString(accessState)).append("\n");
    sb.append("    isCompletionPrerequisite: ").append(toIndentedString(isCompletionPrerequisite)).append("\n");
    sb.append("    blockedBy: ").append(toIndentedString(blockedBy)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    parentSectionId: ").append(toIndentedString(parentSectionId)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    isVisible: ").append(toIndentedString(isVisible)).append("\n");
    sb.append("    isActive: ").append(toIndentedString(isActive)).append("\n");
    sb.append("    activeActivityCount: ").append(toIndentedString(activeActivityCount)).append("\n");
    sb.append("    createdAt: ").append(toIndentedString(createdAt)).append("\n");
    sb.append("    updatedAt: ").append(toIndentedString(updatedAt)).append("\n");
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

