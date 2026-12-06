package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SurveySectionTypeDto;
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
 * CreateTemplateSectionRequestDto
 */

@JsonTypeName("CreateTemplateSectionRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateTemplateSectionRequestDto {

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("section_type")
  private SurveySectionTypeDto sectionType;

  @JsonProperty("order_index")
  private Integer orderIndex;

  public CreateTemplateSectionRequestDto title(String title) {
    this.title = title;
    return this;
  }

  /**
   * Get title
   * @return title
  */
  @NotNull @Size(max = 200) 
  @Schema(name = "title", required = true)
  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public CreateTemplateSectionRequestDto description(String description) {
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

  public CreateTemplateSectionRequestDto sectionType(SurveySectionTypeDto sectionType) {
    this.sectionType = sectionType;
    return this;
  }

  /**
   * Get sectionType
   * @return sectionType
  */
  @NotNull @Valid 
  @Schema(name = "section_type", required = true)
  public SurveySectionTypeDto getSectionType() {
    return sectionType;
  }

  public void setSectionType(SurveySectionTypeDto sectionType) {
    this.sectionType = sectionType;
  }

  public CreateTemplateSectionRequestDto orderIndex(Integer orderIndex) {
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

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateTemplateSectionRequestDto createTemplateSectionRequest = (CreateTemplateSectionRequestDto) o;
    return Objects.equals(this.title, createTemplateSectionRequest.title) &&
        Objects.equals(this.description, createTemplateSectionRequest.description) &&
        Objects.equals(this.sectionType, createTemplateSectionRequest.sectionType) &&
        Objects.equals(this.orderIndex, createTemplateSectionRequest.orderIndex);
  }

  @Override
  public int hashCode() {
    return Objects.hash(title, description, sectionType, orderIndex);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateTemplateSectionRequestDto {\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    sectionType: ").append(toIndentedString(sectionType)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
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

