package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CreateSectionRequestDto
 */

@JsonTypeName("CreateSectionRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateSectionRequestDto {

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("parent_section_id")
  private UUID parentSectionId;

  @JsonProperty("order_index")
  private Integer orderIndex;

  @JsonProperty("is_visible")
  private Boolean isVisible = false;

  @JsonProperty("settings")
  private SectionSettingsRequestDto settings;

  public CreateSectionRequestDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Get title
   * @return title
  */
  @NotNull @Size(min = 1, max = 200) 
  @Schema(name = "title", required = true)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public CreateSectionRequestDto description(String description) {
    this.description = description;
    return this;
  }

  /**
   * Get description
   * @return description
  */
  @Size(min = 0, max = 1000) 
  @Schema(name = "description", required = false)
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public CreateSectionRequestDto parentSectionId(UUID parentSectionId) {
    this.parentSectionId = parentSectionId;
    return this;
  }

  /**
   * Parent section of this subsection. Omit it to create a top-level section. Only one nesting level is supported.
   * @return parentSectionId
  */
  @Valid 
  @Schema(name = "parent_section_id", description = "Parent section of this subsection. Omit it to create a top-level section. Only one nesting level is supported.", required = false)
  public UUID getParentSectionId() {
    return parentSectionId;
  }

  public void setParentSectionId(UUID parentSectionId) {
    this.parentSectionId = parentSectionId;
  }

  public CreateSectionRequestDto orderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
    return this;
  }

  /**
   * Zero-based insert position. Existing active sections at this index or later are shifted one position down, keeping a dense, gap-free order. A value greater than the current section count, or an omitted value, appends the section at the end.
   * minimum: 0
   * @return orderIndex
  */
  @Min(0) 
  @Schema(name = "order_index", description = "Zero-based insert position. Existing active sections at this index or later are shifted one position down, keeping a dense, gap-free order. A value greater than the current section count, or an omitted value, appends the section at the end.", required = false)
  public Integer getOrderIndex() {
    return orderIndex;
  }

  public void setOrderIndex(Integer orderIndex) {
    this.orderIndex = orderIndex;
  }

  public CreateSectionRequestDto isVisible(Boolean isVisible) {
    this.isVisible = isVisible;
    return this;
  }

  /**
   * Whether the section is visible to students. Hidden by default.
   * @return isVisible
  */
  
  @Schema(name = "is_visible", description = "Whether the section is visible to students. Hidden by default.", required = false)
  public Boolean getIsVisible() {
    return isVisible;
  }

  public void setIsVisible(Boolean isVisible) {
    this.isVisible = isVisible;
  }

  public CreateSectionRequestDto settings(SectionSettingsRequestDto settings) {
    this.settings = settings;
    return this;
  }

  /**
   * Get settings
   * @return settings
  */
  @Valid 
  @Schema(name = "settings", required = false)
  public SectionSettingsRequestDto getSettings() {
    return settings;
  }

  public void setSettings(SectionSettingsRequestDto settings) {
    this.settings = settings;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateSectionRequestDto createSectionRequest = (CreateSectionRequestDto) o;
    return Objects.equals(this.title, createSectionRequest.title) &&
        Objects.equals(this.description, createSectionRequest.description) &&
        Objects.equals(this.parentSectionId, createSectionRequest.parentSectionId) &&
        Objects.equals(this.orderIndex, createSectionRequest.orderIndex) &&
        Objects.equals(this.isVisible, createSectionRequest.isVisible) &&
        Objects.equals(this.settings, createSectionRequest.settings);
  }

  @Override
  public int hashCode() {
    return Objects.hash(title, description, parentSectionId, orderIndex, isVisible, settings);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateSectionRequestDto {\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    parentSectionId: ").append(toIndentedString(parentSectionId)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    isVisible: ").append(toIndentedString(isVisible)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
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

