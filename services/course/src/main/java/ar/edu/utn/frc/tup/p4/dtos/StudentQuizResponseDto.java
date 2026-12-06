package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.StudentQuizQuestionDto;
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
 * Student resolution view of a quiz. It never exposes answer keys.
 */

@Schema(name = "StudentQuizResponse", description = "Student resolution view of a quiz. It never exposes answer keys.")
@JsonTypeName("StudentQuizResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StudentQuizResponseDto {

  @JsonProperty("activity_id")
  private UUID activityId;

  @JsonProperty("title")
  private String title;

  @JsonProperty("description")
  private String description;

  @JsonProperty("quiz_version")
  private Integer quizVersion;

  @JsonProperty("question_count")
  private Integer questionCount;

  @JsonProperty("total_points")
  private Integer totalPoints;

  @JsonProperty("already_submitted")
  private Boolean alreadySubmitted;

  @JsonProperty("questions")
  @Valid
  private List<StudentQuizQuestionDto> questions = null;

  public StudentQuizResponseDto activityId(UUID activityId) {
    this.activityId = activityId;
    return this;
  }

  /**
   * Get activityId
   * @return activityId
  */
  @Valid 
  @Schema(name = "activity_id", required = false)
  public UUID getActivityId() {
    return activityId;
  }

  public void setActivityId(UUID activityId) {
    this.activityId = activityId;
  }

  public StudentQuizResponseDto title(String title) {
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

  public StudentQuizResponseDto description(String description) {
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

  public StudentQuizResponseDto quizVersion(Integer quizVersion) {
    this.quizVersion = quizVersion;
    return this;
  }

  /**
   * Version of the questions presented; it must be sent back on submission.
   * @return quizVersion
  */
  
  @Schema(name = "quiz_version", description = "Version of the questions presented; it must be sent back on submission.", required = false)
  public Integer getQuizVersion() {
    return quizVersion;
  }

  public void setQuizVersion(Integer quizVersion) {
    this.quizVersion = quizVersion;
  }

  public StudentQuizResponseDto questionCount(Integer questionCount) {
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

  public StudentQuizResponseDto totalPoints(Integer totalPoints) {
    this.totalPoints = totalPoints;
    return this;
  }

  /**
   * Get totalPoints
   * @return totalPoints
  */
  
  @Schema(name = "total_points", required = false)
  public Integer getTotalPoints() {
    return totalPoints;
  }

  public void setTotalPoints(Integer totalPoints) {
    this.totalPoints = totalPoints;
  }

  public StudentQuizResponseDto alreadySubmitted(Boolean alreadySubmitted) {
    this.alreadySubmitted = alreadySubmitted;
    return this;
  }

  /**
   * Get alreadySubmitted
   * @return alreadySubmitted
  */
  
  @Schema(name = "already_submitted", required = false)
  public Boolean getAlreadySubmitted() {
    return alreadySubmitted;
  }

  public void setAlreadySubmitted(Boolean alreadySubmitted) {
    this.alreadySubmitted = alreadySubmitted;
  }

  public StudentQuizResponseDto questions(List<StudentQuizQuestionDto> questions) {
    this.questions = questions;
    return this;
  }

  public StudentQuizResponseDto addQuestionsItem(StudentQuizQuestionDto questionsItem) {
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
  public List<StudentQuizQuestionDto> getQuestions() {
    return questions;
  }

  public void setQuestions(List<StudentQuizQuestionDto> questions) {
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
    StudentQuizResponseDto studentQuizResponse = (StudentQuizResponseDto) o;
    return Objects.equals(this.activityId, studentQuizResponse.activityId) &&
        Objects.equals(this.title, studentQuizResponse.title) &&
        Objects.equals(this.description, studentQuizResponse.description) &&
        Objects.equals(this.quizVersion, studentQuizResponse.quizVersion) &&
        Objects.equals(this.questionCount, studentQuizResponse.questionCount) &&
        Objects.equals(this.totalPoints, studentQuizResponse.totalPoints) &&
        Objects.equals(this.alreadySubmitted, studentQuizResponse.alreadySubmitted) &&
        Objects.equals(this.questions, studentQuizResponse.questions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(activityId, title, description, quizVersion, questionCount, totalPoints, alreadySubmitted, questions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StudentQuizResponseDto {\n");
    sb.append("    activityId: ").append(toIndentedString(activityId)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    quizVersion: ").append(toIndentedString(quizVersion)).append("\n");
    sb.append("    questionCount: ").append(toIndentedString(questionCount)).append("\n");
    sb.append("    totalPoints: ").append(toIndentedString(totalPoints)).append("\n");
    sb.append("    alreadySubmitted: ").append(toIndentedString(alreadySubmitted)).append("\n");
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

