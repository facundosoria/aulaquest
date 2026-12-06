package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.FormSectionDto;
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
 * SurveyTemplateResponseDto
 */

@JsonTypeName("SurveyTemplateResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SurveyTemplateResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("system_default")
  private Boolean systemDefault;

  @JsonProperty("active")
  private Boolean active;

  @JsonProperty("sections")
  @Valid
  private List<FormSectionDto> sections = null;

  public SurveyTemplateResponseDto id(UUID id) {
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

  public SurveyTemplateResponseDto title(String title) {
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

  public SurveyTemplateResponseDto description(String description) {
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

  public SurveyTemplateResponseDto systemDefault(Boolean systemDefault) {
    this.systemDefault = systemDefault;
    return this;
  }

  /**
   * Get systemDefault
   * @return systemDefault
  */
  
  @Schema(name = "system_default", required = false)
  public Boolean getSystemDefault() {
    return systemDefault;
  }

  public void setSystemDefault(Boolean systemDefault) {
    this.systemDefault = systemDefault;
  }

  public SurveyTemplateResponseDto active(Boolean active) {
    this.active = active;
    return this;
  }

  /**
   * Get active
   * @return active
  */
  
  @Schema(name = "active", required = false)
  public Boolean getActive() {
    return active;
  }

  public void setActive(Boolean active) {
    this.active = active;
  }

  public SurveyTemplateResponseDto sections(List<FormSectionDto> sections) {
    this.sections = sections;
    return this;
  }

  public SurveyTemplateResponseDto addSectionsItem(FormSectionDto sectionsItem) {
    if (this.sections == null) {
      this.sections = new ArrayList<>();
    }
    this.sections.add(sectionsItem);
    return this;
  }

  /**
   * Get sections
   * @return sections
  */
  @Valid 
  @Schema(name = "sections", required = false)
  public List<FormSectionDto> getSections() {
    return sections;
  }

  public void setSections(List<FormSectionDto> sections) {
    this.sections = sections;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SurveyTemplateResponseDto surveyTemplateResponse = (SurveyTemplateResponseDto) o;
    return Objects.equals(this.id, surveyTemplateResponse.id) &&
        Objects.equals(this.title, surveyTemplateResponse.title) &&
        Objects.equals(this.description, surveyTemplateResponse.description) &&
        Objects.equals(this.systemDefault, surveyTemplateResponse.systemDefault) &&
        Objects.equals(this.active, surveyTemplateResponse.active) &&
        Objects.equals(this.sections, surveyTemplateResponse.sections);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, title, description, systemDefault, active, sections);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SurveyTemplateResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    systemDefault: ").append(toIndentedString(systemDefault)).append("\n");
    sb.append("    active: ").append(toIndentedString(active)).append("\n");
    sb.append("    sections: ").append(toIndentedString(sections)).append("\n");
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

