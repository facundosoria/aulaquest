package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizQuestionResponseDto;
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
 * Full activity definition for teaching staff, including answer keys.
 */

@Schema(name = "ActivityResponse", description = "Full activity definition for teaching staff, including answer keys.")
@JsonTypeName("ActivityResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ActivityResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_section_id")
  private UUID courseSectionId;

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("activity_type")
  private ActivityTypeDto activityType;

  @JsonProperty("order_index")
  private Integer orderIndex;

  @JsonProperty("is_visible")
  private Boolean isVisible;

  @JsonProperty("is_blocking")
  private Boolean isBlocking;

  @JsonProperty("is_active")
  private Boolean isActive;

  @JsonProperty("quiz_version")
  private Integer quizVersion;

  @JsonProperty("question_count")
  private Integer questionCount;

  @JsonProperty("total_points")
  private Integer totalPoints;

  @JsonProperty("submission_count")
  private Long submissionCount;

  @JsonProperty("questions_locked")
  private Boolean questionsLocked;

  @JsonProperty("questions")
  @Valid
  private List<QuizQuestionResponseDto> questions = null;

  @JsonProperty("created_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime createdAt;

  @JsonProperty("updated_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime updatedAt;

  public ActivityResponseDto id(UUID id) {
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

  public ActivityResponseDto courseSectionId(UUID courseSectionId) {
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

  public ActivityResponseDto courseCohortId(UUID courseCohortId) {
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

  public ActivityResponseDto title(String title) {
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

  public ActivityResponseDto description(String description) {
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

  public ActivityResponseDto activityType(ActivityTypeDto activityType) {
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

  public ActivityResponseDto orderIndex(Integer orderIndex) {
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

  public ActivityResponseDto isVisible(Boolean isVisible) {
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

  public ActivityResponseDto isBlocking(Boolean isBlocking) {
    this.isBlocking = isBlocking;
    return this;
  }

  /**
   * Get isBlocking
   * @return isBlocking
  */
  
  @Schema(name = "is_blocking", required = false)
  public Boolean getIsBlocking() {
    return isBlocking;
  }

  public void setIsBlocking(Boolean isBlocking) {
    this.isBlocking = isBlocking;
  }

  public ActivityResponseDto isActive(Boolean isActive) {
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

  public ActivityResponseDto quizVersion(Integer quizVersion) {
    this.quizVersion = quizVersion;
    return this;
  }

  /**
   * Get quizVersion
   * @return quizVersion
  */
  
  @Schema(name = "quiz_version", required = false)
  public Integer getQuizVersion() {
    return quizVersion;
  }

  public void setQuizVersion(Integer quizVersion) {
    this.quizVersion = quizVersion;
  }

  public ActivityResponseDto questionCount(Integer questionCount) {
    this.questionCount = questionCount;
    return this;
  }

  /**
   * Get questionCount
   * @return questionCount
  */
  
  @Schema(name = "question_count", required = false)
  public Integer getQuestionCount() {
    return questionCount;
  }

  public void setQuestionCount(Integer questionCount) {
    this.questionCount = questionCount;
  }

  public ActivityResponseDto totalPoints(Integer totalPoints) {
    this.totalPoints = totalPoints;
    return this;
  }

  /**
   * Always equal to questionCount (1 point per question).
   * @return totalPoints
  */
  
  @Schema(name = "total_points", description = "Always equal to questionCount (1 point per question).", required = false)
  public Integer getTotalPoints() {
    return totalPoints;
  }

  public void setTotalPoints(Integer totalPoints) {
    this.totalPoints = totalPoints;
  }

  public ActivityResponseDto submissionCount(Long submissionCount) {
    this.submissionCount = submissionCount;
    return this;
  }

  /**
   * Get submissionCount
   * @return submissionCount
  */
  
  @Schema(name = "submission_count", required = false)
  public Long getSubmissionCount() {
    return submissionCount;
  }

  public void setSubmissionCount(Long submissionCount) {
    this.submissionCount = submissionCount;
  }

  public ActivityResponseDto questionsLocked(Boolean questionsLocked) {
    this.questionsLocked = questionsLocked;
    return this;
  }

  /**
   * True once at least one attempt exists; questions and keys can no longer change.
   * @return questionsLocked
  */
  
  @Schema(name = "questions_locked", description = "True once at least one attempt exists; questions and keys can no longer change.", required = false)
  public Boolean getQuestionsLocked() {
    return questionsLocked;
  }

  public void setQuestionsLocked(Boolean questionsLocked) {
    this.questionsLocked = questionsLocked;
  }

  public ActivityResponseDto questions(List<QuizQuestionResponseDto> questions) {
    this.questions = questions;
    return this;
  }

  public ActivityResponseDto addQuestionsItem(QuizQuestionResponseDto questionsItem) {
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
  public List<QuizQuestionResponseDto> getQuestions() {
    return questions;
  }

  public void setQuestions(List<QuizQuestionResponseDto> questions) {
    this.questions = questions;
  }

  public ActivityResponseDto createdAt(OffsetDateTime createdAt) {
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

  public ActivityResponseDto updatedAt(OffsetDateTime updatedAt) {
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
    ActivityResponseDto activityResponse = (ActivityResponseDto) o;
    return Objects.equals(this.id, activityResponse.id) &&
        Objects.equals(this.courseSectionId, activityResponse.courseSectionId) &&
        Objects.equals(this.courseCohortId, activityResponse.courseCohortId) &&
        Objects.equals(this.title, activityResponse.title) &&
        Objects.equals(this.description, activityResponse.description) &&
        Objects.equals(this.activityType, activityResponse.activityType) &&
        Objects.equals(this.orderIndex, activityResponse.orderIndex) &&
        Objects.equals(this.isVisible, activityResponse.isVisible) &&
        Objects.equals(this.isBlocking, activityResponse.isBlocking) &&
        Objects.equals(this.isActive, activityResponse.isActive) &&
        Objects.equals(this.quizVersion, activityResponse.quizVersion) &&
        Objects.equals(this.questionCount, activityResponse.questionCount) &&
        Objects.equals(this.totalPoints, activityResponse.totalPoints) &&
        Objects.equals(this.submissionCount, activityResponse.submissionCount) &&
        Objects.equals(this.questionsLocked, activityResponse.questionsLocked) &&
        Objects.equals(this.questions, activityResponse.questions) &&
        Objects.equals(this.createdAt, activityResponse.createdAt) &&
        Objects.equals(this.updatedAt, activityResponse.updatedAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseSectionId, courseCohortId, title, description, activityType, orderIndex, isVisible, isBlocking, isActive, quizVersion, questionCount, totalPoints, submissionCount, questionsLocked, questions, createdAt, updatedAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ActivityResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseSectionId: ").append(toIndentedString(courseSectionId)).append("\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    activityType: ").append(toIndentedString(activityType)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    isVisible: ").append(toIndentedString(isVisible)).append("\n");
    sb.append("    isBlocking: ").append(toIndentedString(isBlocking)).append("\n");
    sb.append("    isActive: ").append(toIndentedString(isActive)).append("\n");
    sb.append("    quizVersion: ").append(toIndentedString(quizVersion)).append("\n");
    sb.append("    questionCount: ").append(toIndentedString(questionCount)).append("\n");
    sb.append("    totalPoints: ").append(toIndentedString(totalPoints)).append("\n");
    sb.append("    submissionCount: ").append(toIndentedString(submissionCount)).append("\n");
    sb.append("    questionsLocked: ").append(toIndentedString(questionsLocked)).append("\n");
    sb.append("    questions: ").append(toIndentedString(questions)).append("\n");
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

