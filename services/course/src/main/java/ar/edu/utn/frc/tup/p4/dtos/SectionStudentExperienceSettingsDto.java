package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * SectionStudentExperienceSettingsDto
 */

@JsonTypeName("SectionStudentExperienceSettings")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionStudentExperienceSettingsDto {

  @JsonProperty("show_progress")
  private Boolean showProgress;

  @JsonProperty("show_completion")
  private Boolean showCompletion;

  public SectionStudentExperienceSettingsDto showProgress(Boolean showProgress) {
    this.showProgress = showProgress;
    return this;
  }

  /**
   * Defaults to true. Controls presentation, not progress calculation.
   * @return showProgress
  */
  
  @Schema(name = "show_progress", description = "Defaults to true. Controls presentation, not progress calculation.", required = false)
  public Boolean getShowProgress() {
    return showProgress;
  }

  public void setShowProgress(Boolean showProgress) {
    this.showProgress = showProgress;
  }

  public SectionStudentExperienceSettingsDto showCompletion(Boolean showCompletion) {
    this.showCompletion = showCompletion;
    return this;
  }

  /**
   * Defaults to true. Controls presentation, not completion requirements.
   * @return showCompletion
  */
  
  @Schema(name = "show_completion", description = "Defaults to true. Controls presentation, not completion requirements.", required = false)
  public Boolean getShowCompletion() {
    return showCompletion;
  }

  public void setShowCompletion(Boolean showCompletion) {
    this.showCompletion = showCompletion;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionStudentExperienceSettingsDto sectionStudentExperienceSettings = (SectionStudentExperienceSettingsDto) o;
    return Objects.equals(this.showProgress, sectionStudentExperienceSettings.showProgress) &&
        Objects.equals(this.showCompletion, sectionStudentExperienceSettings.showCompletion);
  }

  @Override
  public int hashCode() {
    return Objects.hash(showProgress, showCompletion);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionStudentExperienceSettingsDto {\n");
    sb.append("    showProgress: ").append(toIndentedString(showProgress)).append("\n");
    sb.append("    showCompletion: ").append(toIndentedString(showCompletion)).append("\n");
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

