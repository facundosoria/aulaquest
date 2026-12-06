package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * Configurable data of a Course Cohort. Omitted fields keep their value; a settings key sent as null or empty text is removed. 
 */

@Schema(name = "UpdateCourseCohortRequest", description = "Configurable data of a Course Cohort. Omitted fields keep their value; a settings key sent as null or empty text is removed. ")
@JsonTypeName("UpdateCourseCohortRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateCourseCohortRequestDto {

  @JsonProperty("course_base_id")
  private UUID courseBaseId;

  @JsonProperty("start_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate startDate;

  @JsonProperty("end_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate endDate;

  @JsonProperty("settings")
  private Object settings;

  @JsonProperty("organization")
  private String organization;

  @JsonProperty("git_organization")
  private String gitOrganization;

  @JsonProperty("ai_enabled")
  private Boolean aiEnabled;

  @JsonProperty("authoring_enabled")
  private JsonNullable<Boolean> authoringEnabled = JsonNullable.undefined();

  public UpdateCourseCohortRequestDto courseBaseId(UUID courseBaseId) {
    this.courseBaseId = courseBaseId;
    return this;
  }

  /**
   * Active subject (Course Base) the cohort moves to.
   * @return courseBaseId
  */
  @Valid
  @Schema(name = "course_base_id", description = "Active subject (Course Base) the cohort moves to.", required = false)
  public UUID getCourseBaseId() {
    return courseBaseId;
  }

  public void setCourseBaseId(UUID courseBaseId) {
    this.courseBaseId = courseBaseId;
  }

  public UpdateCourseCohortRequestDto startDate(LocalDate startDate) {
    this.startDate = startDate;
    return this;
  }

  /**
   * Get startDate
   * @return startDate
  */
  @Valid 
  @Schema(name = "start_date", required = false)
  public LocalDate getStartDate() {
    return startDate;
  }

  public void setStartDate(LocalDate startDate) {
    this.startDate = startDate;
  }

  public UpdateCourseCohortRequestDto endDate(LocalDate endDate) {
    this.endDate = endDate;
    return this;
  }

  /**
   * Get endDate
   * @return endDate
  */
  @Valid 
  @Schema(name = "end_date", required = false)
  public LocalDate getEndDate() {
    return endDate;
  }

  public void setEndDate(LocalDate endDate) {
    this.endDate = endDate;
  }

  public UpdateCourseCohortRequestDto settings(Object settings) {
    this.settings = settings;
    return this;
  }

  /**
   * Get settings
   * @return settings
  */
  
  @Schema(name = "settings", required = false)
  public Object getSettings() {
    return settings;
  }

  public void setSettings(Object settings) {
    this.settings = settings;
  }

  public UpdateCourseCohortRequestDto organization(String organization) {
    this.organization = organization;
    return this;
  }

  /**
   * Optional Git organization associated with the cohort (e.g. GitHub organization)
   * @return organization
  */
  
  @Schema(name = "organization", description = "Optional Git organization associated with the cohort (e.g. GitHub organization)", required = false)
  public String getOrganization() {
    return organization;
  }

  public void setOrganization(String organization) {
    this.organization = organization;
  }

  public UpdateCourseCohortRequestDto gitOrganization(String gitOrganization) {
    this.gitOrganization = gitOrganization;
    return this;
  }

  /**
   * Optional alias for Git organization associated with the cohort
   * @return gitOrganization
  */
  
  @Schema(name = "git_organization", description = "Optional alias for Git organization associated with the cohort", required = false)
  public String getGitOrganization() {
    return gitOrganization;
  }

  public void setGitOrganization(String gitOrganization) {
    this.gitOrganization = gitOrganization;
  }

  public UpdateCourseCohortRequestDto aiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
    return this;
  }

  /**
   * Whether the cohort uses AI features
   * @return aiEnabled
  */
  
  @Schema(name = "ai_enabled", description = "Whether the cohort uses AI features", required = false)
  public Boolean getAiEnabled() {
    return aiEnabled;
  }

  public void setAiEnabled(Boolean aiEnabled) {
    this.aiEnabled = aiEnabled;
  }

  public UpdateCourseCohortRequestDto authoringEnabled(Boolean authoringEnabled) {
    this.authoringEnabled = JsonNullable.of(authoringEnabled);
    return this;
  }

  /**
   * Optional authoring preference. Absent or null keeps the current value; true stores it and false disables it without changing AI. Only a JSON boolean is accepted. 
   * @return authoringEnabled
  */
  
  @Schema(name = "authoring_enabled", description = "Optional authoring preference. Absent or null keeps the current value; true stores it and false disables it without changing AI. Only a JSON boolean is accepted. ", required = false)
  public JsonNullable<Boolean> getAuthoringEnabled() {
    return authoringEnabled;
  }

  public void setAuthoringEnabled(JsonNullable<Boolean> authoringEnabled) {
    this.authoringEnabled = authoringEnabled;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    UpdateCourseCohortRequestDto updateCourseCohortRequest = (UpdateCourseCohortRequestDto) o;
    return Objects.equals(this.courseBaseId, updateCourseCohortRequest.courseBaseId) &&
        Objects.equals(this.startDate, updateCourseCohortRequest.startDate) &&
        Objects.equals(this.endDate, updateCourseCohortRequest.endDate) &&
        Objects.equals(this.settings, updateCourseCohortRequest.settings) &&
        Objects.equals(this.organization, updateCourseCohortRequest.organization) &&
        Objects.equals(this.gitOrganization, updateCourseCohortRequest.gitOrganization) &&
        Objects.equals(this.aiEnabled, updateCourseCohortRequest.aiEnabled) &&
        equalsNullable(this.authoringEnabled, updateCourseCohortRequest.authoringEnabled);
  }

  private static <T> boolean equalsNullable(JsonNullable<T> a, JsonNullable<T> b) {
    return a == b || (a != null && b != null && a.isPresent() && b.isPresent() && Objects.deepEquals(a.get(), b.get()));
  }

  @Override
  public int hashCode() {
    return Objects.hash(courseBaseId, startDate, endDate, settings, organization, gitOrganization, aiEnabled, hashCodeNullable(authoringEnabled));
  }

  private static <T> int hashCodeNullable(JsonNullable<T> a) {
    if (a == null) {
      return 1;
    }
    return a.isPresent() ? Arrays.deepHashCode(new Object[]{a.get()}) : 31;
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateCourseCohortRequestDto {\n");
    sb.append("    courseBaseId: ").append(toIndentedString(courseBaseId)).append("\n");
    sb.append("    startDate: ").append(toIndentedString(startDate)).append("\n");
    sb.append("    endDate: ").append(toIndentedString(endDate)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
    sb.append("    organization: ").append(toIndentedString(organization)).append("\n");
    sb.append("    gitOrganization: ").append(toIndentedString(gitOrganization)).append("\n");
    sb.append("    aiEnabled: ").append(toIndentedString(aiEnabled)).append("\n");
    sb.append("    authoringEnabled: ").append(toIndentedString(authoringEnabled)).append("\n");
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

