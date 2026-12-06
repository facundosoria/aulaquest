package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.FormQuestionDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveySectionTypeDto;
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
 * FormSectionDto
 */

@JsonTypeName("FormSection")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class FormSectionDto {

  @JsonProperty("section_id")
  private UUID sectionId;

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("section_type")
  private SurveySectionTypeDto sectionType;

  @JsonProperty("order_index")
  private Integer orderIndex;

  @JsonProperty("questions")
  @Valid
  private List<FormQuestionDto> questions = null;

  public FormSectionDto sectionId(UUID sectionId) {
    this.sectionId = sectionId;
    return this;
  }

  /**
   * Get sectionId
   * @return sectionId
  */
  @Valid 
  @Schema(name = "section_id", required = false)
  public UUID getSectionId() {
    return sectionId;
  }

  public void setSectionId(UUID sectionId) {
    this.sectionId = sectionId;
  }

  public FormSectionDto title(String title) {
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

  public FormSectionDto description(String description) {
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

  public FormSectionDto sectionType(SurveySectionTypeDto sectionType) {
    this.sectionType = sectionType;
    return this;
  }

  /**
   * Get sectionType
   * @return sectionType
  */
  @Valid 
  @Schema(name = "section_type", required = false)
  public SurveySectionTypeDto getSectionType() {
    return sectionType;
  }

  public void setSectionType(SurveySectionTypeDto sectionType) {
    this.sectionType = sectionType;
  }

  public FormSectionDto orderIndex(Integer orderIndex) {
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

  public FormSectionDto questions(List<FormQuestionDto> questions) {
    this.questions = questions;
    return this;
  }

  public FormSectionDto addQuestionsItem(FormQuestionDto questionsItem) {
    if (this.questions == null) {
      this.questions = new ArrayList<>();
    }
    this.questions.add(questionsItem);
    return this;
  }

  /**
   * Get questions
   * @return questions
  */
  @Valid 
  @Schema(name = "questions", required = false)
  public List<FormQuestionDto> getQuestions() {
    return questions;
  }

  public void setQuestions(List<FormQuestionDto> questions) {
    this.questions = questions;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    FormSectionDto formSection = (FormSectionDto) o;
    return Objects.equals(this.sectionId, formSection.sectionId) &&
        Objects.equals(this.title, formSection.title) &&
        Objects.equals(this.description, formSection.description) &&
        Objects.equals(this.sectionType, formSection.sectionType) &&
        Objects.equals(this.orderIndex, formSection.orderIndex) &&
        Objects.equals(this.questions, formSection.questions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(sectionId, title, description, sectionType, orderIndex, questions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class FormSectionDto {\n");
    sb.append("    sectionId: ").append(toIndentedString(sectionId)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    sectionType: ").append(toIndentedString(sectionType)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    questions: ").append(toIndentedString(questions)).append("\n");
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

