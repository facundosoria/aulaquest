package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonValue;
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
 * Persisted grade of a single attempt.
 */

@Schema(name = "QuizResultResponse", description = "Persisted grade of a single attempt.")
@JsonTypeName("QuizResultResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class QuizResultResponseDto {

  @JsonProperty("activity_id")
  private UUID activityId;

  @JsonProperty("score")
  private Integer score;

  @JsonProperty("total_points")
  private Integer totalPoints;

  @JsonProperty("grade")
  private String grade;

  /**
   * Gets or Sets status
   */
  public enum StatusEnum {
    COMPLETED("COMPLETED");

    private String value;

    StatusEnum(String value) {
      this.value = value;
    }

    @JsonValue
    public String getValue() {
      return value;
    }

    @Override
    public String toString() {
      return String.valueOf(value);
    }

    @JsonCreator
    public static StatusEnum fromValue(String value) {
      for (StatusEnum b : StatusEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("status")
  private StatusEnum status;

  @JsonProperty("quiz_version")
  private Integer quizVersion;

  @JsonProperty("submitted_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime submittedAt;

  public QuizResultResponseDto activityId(UUID activityId) {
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

  public QuizResultResponseDto score(Integer score) {
    this.score = score;
    return this;
  }

  /**
   * Obtained points (correct answers).
   * @return score
  */
  
  @Schema(name = "score", description = "Obtained points (correct answers).", required = false)
  public Integer getScore() {
    return score;
  }

  public void setScore(Integer score) {
    this.score = score;
  }

  public QuizResultResponseDto totalPoints(Integer totalPoints) {
    this.totalPoints = totalPoints;
    return this;
  }

  /**
   * Total points (number of questions).
   * @return totalPoints
  */
  
  @Schema(name = "total_points", description = "Total points (number of questions).", required = false)
  public Integer getTotalPoints() {
    return totalPoints;
  }

  public void setTotalPoints(Integer totalPoints) {
    this.totalPoints = totalPoints;
  }

  public QuizResultResponseDto grade(String grade) {
    this.grade = grade;
    return this;
  }

  /**
   * Grade formatted as obtained/total, for example 7/10.
   * @return grade
  */
  
  @Schema(name = "grade", example = "7/10", description = "Grade formatted as obtained/total, for example 7/10.", required = false)
  public String getGrade() {
    return grade;
  }

  public void setGrade(String grade) {
    this.grade = grade;
  }

  public QuizResultResponseDto status(StatusEnum status) {
    this.status = status;
    return this;
  }

  /**
   * Get status
   * @return status
  */
  
  @Schema(name = "status", required = false)
  public StatusEnum getStatus() {
    return status;
  }

  public void setStatus(StatusEnum status) {
    this.status = status;
  }

  public QuizResultResponseDto quizVersion(Integer quizVersion) {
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

  public QuizResultResponseDto submittedAt(OffsetDateTime submittedAt) {
    this.submittedAt = submittedAt;
    return this;
  }

  /**
   * Get submittedAt
   * @return submittedAt
  */
  @Valid 
  @Schema(name = "submitted_at", required = false)
  public OffsetDateTime getSubmittedAt() {
    return submittedAt;
  }

  public void setSubmittedAt(OffsetDateTime submittedAt) {
    this.submittedAt = submittedAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    QuizResultResponseDto quizResultResponse = (QuizResultResponseDto) o;
    return Objects.equals(this.activityId, quizResultResponse.activityId) &&
        Objects.equals(this.score, quizResultResponse.score) &&
        Objects.equals(this.totalPoints, quizResultResponse.totalPoints) &&
        Objects.equals(this.grade, quizResultResponse.grade) &&
        Objects.equals(this.status, quizResultResponse.status) &&
        Objects.equals(this.quizVersion, quizResultResponse.quizVersion) &&
        Objects.equals(this.submittedAt, quizResultResponse.submittedAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(activityId, score, totalPoints, grade, status, quizVersion, submittedAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class QuizResultResponseDto {\n");
    sb.append("    activityId: ").append(toIndentedString(activityId)).append("\n");
    sb.append("    score: ").append(toIndentedString(score)).append("\n");
    sb.append("    totalPoints: ").append(toIndentedString(totalPoints)).append("\n");
    sb.append("    grade: ").append(toIndentedString(grade)).append("\n");
    sb.append("    status: ").append(toIndentedString(status)).append("\n");
    sb.append("    quizVersion: ").append(toIndentedString(quizVersion)).append("\n");
    sb.append("    submittedAt: ").append(toIndentedString(submittedAt)).append("\n");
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

