package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.QuizQuestionInputDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * Update payload of a fixed-score quiz. When questions is omitted the current questions are kept. Unknown properties (scores, weights, attempts, timers, passing thresholds, completion criteria) are rejected with 400. 
 */

@Schema(name = "UpdateQuizActivityRequest", description = "Update payload of a fixed-score quiz. When questions is omitted the current questions are kept. Unknown properties (scores, weights, attempts, timers, passing thresholds, completion criteria) are rejected with 400. ")
@JsonTypeName("UpdateQuizActivityRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateQuizActivityRequestDto {

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("is_visible")
  private Boolean isVisible;

  @JsonProperty("is_blocking")
  private Boolean isBlocking;

  @JsonProperty("questions")
  @Valid
  private List<QuizQuestionInputDto> questions = null;

  public UpdateQuizActivityRequestDto title(String title) {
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

  public UpdateQuizActivityRequestDto description(String description) {
    this.description = description;
    return this;
  }

  /**
   * Get description
   * @return description
  */
  @Size(min = 0, max = 2000) 
  @Schema(name = "description", required = false)
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public UpdateQuizActivityRequestDto isVisible(Boolean isVisible) {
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

  public UpdateQuizActivityRequestDto isBlocking(Boolean isBlocking) {
    this.isBlocking = isBlocking;
    return this;
  }

  /**
   * When true, the cohort cannot be archived while a student with a valid enrollment has not submitted this quiz. 
   * @return isBlocking
  */
  
  @Schema(name = "is_blocking", description = "When true, the cohort cannot be archived while a student with a valid enrollment has not submitted this quiz. ", required = false)
  public Boolean getIsBlocking() {
    return isBlocking;
  }

  public void setIsBlocking(Boolean isBlocking) {
    this.isBlocking = isBlocking;
  }

  public UpdateQuizActivityRequestDto questions(List<QuizQuestionInputDto> questions) {
    this.questions = questions;
    return this;
  }

  public UpdateQuizActivityRequestDto addQuestionsItem(QuizQuestionInputDto questionsItem) {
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
  @Valid @Size(min = 1, max = 100) 
  @Schema(name = "questions", required = false)
  public List<QuizQuestionInputDto> getQuestions() {
    return questions;
  }

  public void setQuestions(List<QuizQuestionInputDto> questions) {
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
    UpdateQuizActivityRequestDto updateQuizActivityRequest = (UpdateQuizActivityRequestDto) o;
    return Objects.equals(this.title, updateQuizActivityRequest.title) &&
        Objects.equals(this.description, updateQuizActivityRequest.description) &&
        Objects.equals(this.isVisible, updateQuizActivityRequest.isVisible) &&
        Objects.equals(this.isBlocking, updateQuizActivityRequest.isBlocking) &&
        Objects.equals(this.questions, updateQuizActivityRequest.questions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(title, description, isVisible, isBlocking, questions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateQuizActivityRequestDto {\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    isVisible: ").append(toIndentedString(isVisible)).append("\n");
    sb.append("    isBlocking: ").append(toIndentedString(isBlocking)).append("\n");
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

