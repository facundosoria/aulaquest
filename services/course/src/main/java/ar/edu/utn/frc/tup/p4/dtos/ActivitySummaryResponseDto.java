package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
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
 * Activity list item. Never contains questions nor answer keys.
 */

@Schema(name = "ActivitySummaryResponse", description = "Activity list item. Never contains questions nor answer keys.")
@JsonTypeName("ActivitySummaryResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class ActivitySummaryResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_section_id")
  private UUID courseSectionId;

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

  @JsonProperty("question_count")
  private Integer questionCount;

  @JsonProperty("total_points")
  private Integer totalPoints;

  @JsonProperty("completed_by_me")
  private Boolean completedByMe;

  public ActivitySummaryResponseDto id(UUID id) {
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

  public ActivitySummaryResponseDto courseSectionId(UUID courseSectionId) {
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

  public ActivitySummaryResponseDto title(String title) {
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

  public ActivitySummaryResponseDto description(String description) {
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

  public ActivitySummaryResponseDto activityType(ActivityTypeDto activityType) {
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

  public ActivitySummaryResponseDto orderIndex(Integer orderIndex) {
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

  public ActivitySummaryResponseDto isVisible(Boolean isVisible) {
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

  public ActivitySummaryResponseDto isBlocking(Boolean isBlocking) {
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

  public ActivitySummaryResponseDto questionCount(Integer questionCount) {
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

  public ActivitySummaryResponseDto totalPoints(Integer totalPoints) {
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

  public ActivitySummaryResponseDto completedByMe(Boolean completedByMe) {
    this.completedByMe = completedByMe;
    return this;
  }

  /**
   * True when the authenticated student already submitted the quiz. Always false for staff.
   * @return completedByMe
  */
  
  @Schema(name = "completed_by_me", description = "True when the authenticated student already submitted the quiz. Always false for staff.", required = false)
  public Boolean getCompletedByMe() {
    return completedByMe;
  }

  public void setCompletedByMe(Boolean completedByMe) {
    this.completedByMe = completedByMe;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ActivitySummaryResponseDto activitySummaryResponse = (ActivitySummaryResponseDto) o;
    return Objects.equals(this.id, activitySummaryResponse.id) &&
        Objects.equals(this.courseSectionId, activitySummaryResponse.courseSectionId) &&
        Objects.equals(this.title, activitySummaryResponse.title) &&
        Objects.equals(this.description, activitySummaryResponse.description) &&
        Objects.equals(this.activityType, activitySummaryResponse.activityType) &&
        Objects.equals(this.orderIndex, activitySummaryResponse.orderIndex) &&
        Objects.equals(this.isVisible, activitySummaryResponse.isVisible) &&
        Objects.equals(this.isBlocking, activitySummaryResponse.isBlocking) &&
        Objects.equals(this.questionCount, activitySummaryResponse.questionCount) &&
        Objects.equals(this.totalPoints, activitySummaryResponse.totalPoints) &&
        Objects.equals(this.completedByMe, activitySummaryResponse.completedByMe);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseSectionId, title, description, activityType, orderIndex, isVisible, isBlocking, questionCount, totalPoints, completedByMe);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class ActivitySummaryResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseSectionId: ").append(toIndentedString(courseSectionId)).append("\n");
    sb.append("    title: ").append(toIndentedString(title)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    activityType: ").append(toIndentedString(activityType)).append("\n");
    sb.append("    orderIndex: ").append(toIndentedString(orderIndex)).append("\n");
    sb.append("    isVisible: ").append(toIndentedString(isVisible)).append("\n");
    sb.append("    isBlocking: ").append(toIndentedString(isBlocking)).append("\n");
    sb.append("    questionCount: ").append(toIndentedString(questionCount)).append("\n");
    sb.append("    totalPoints: ").append(toIndentedString(totalPoints)).append("\n");
    sb.append("    completedByMe: ").append(toIndentedString(completedByMe)).append("\n");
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

