package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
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
 * Creation payload of a fixed-score quiz. Unknown properties (scores, weights, attempts, timers, passing thresholds, completion criteria, visibility) are rejected with 400. 
 */

@Schema(name = "CreateQuizActivityRequest", description = "Creation payload of a fixed-score quiz. Unknown properties (scores, weights, attempts, timers, passing thresholds, completion criteria, visibility) are rejected with 400. ")
@JsonTypeName("CreateQuizActivityRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateQuizActivityRequestDto {

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("activity_type")
  private ActivityTypeDto activityType;

  @JsonProperty("is_blocking")
  private Boolean isBlocking;

  @JsonProperty("questions")
  @Valid
  private List<QuizQuestionInputDto> questions = new ArrayList<>();

  public CreateQuizActivityRequestDto title(String title) {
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

  public CreateQuizActivityRequestDto description(String description) {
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

  public CreateQuizActivityRequestDto activityType(ActivityTypeDto activityType) {
    this.activityType = activityType;
    return this;
  }

  /**
   * Get activityType
   * @return activityType
  */
  @Valid 
  @Schema(name = "activity_type", required = false)
  public ActivityTypeDto getActivityType() {
    return activityType;
  }

  public void setActivityType(ActivityTypeDto activityType) {
    this.activityType = activityType;
  }

  public CreateQuizActivityRequestDto isBlocking(Boolean isBlocking) {
    this.isBlocking = isBlocking;
    return this;
  }

  /**
   * When true, the cohort cannot be archived while a student with a valid enrollment has not submitted this quiz. Defaults to false. 
   * @return isBlocking
  */
  
  @Schema(name = "is_blocking", description = "When true, the cohort cannot be archived while a student with a valid enrollment has not submitted this quiz. Defaults to false. ", required = false)
  public Boolean getIsBlocking() {
    return isBlocking;
  }

  public void setIsBlocking(Boolean isBlocking) {
    this.isBlocking = isBlocking;
  }

  public CreateQuizActivityRequestDto questions(List<QuizQuestionInputDto> questions) {
    this.questions = questions;
    return this;
  }

  public CreateQuizActivityRequestDto addQuestionsItem(QuizQuestionInputDto questionsItem) {
    this.questions.add(questionsItem);
    return this;
  }

  /**
   * Get questions
   * @return questions
  */
  @NotNull @Valid @Size(min = 1, max = 100) 
  @Schema(name = "questions", required = true)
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
    CreateQuizActivityRequestDto createQuizActivityRequest = (CreateQuizActivityRequestDto) o;
    return Objects.equals(this.title, createQuizActivityRequest.title) &&
        Objects.equals(this.description, createQuizActivityRequest.description) &&
        Objects.equals(this.activityType, createQuizActivityRequest.activityType) &&
        Objects.equals(this.isBlocking, createQuizActivityRequest.isBlocking) &&
        Objects.equals(this.questions, createQuizActivityRequest.questions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(title, description, activityType, isBlocking, questions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateQuizActivityRequestDto {\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    activityType: ").append(toIndentedString(activityType)).append("\n");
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

