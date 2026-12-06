package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.SectionContentSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionNavigationSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionPresentationSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionStudentExperienceSettingsDto;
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
 * SectionSettingsResponseDto
 */

@JsonTypeName("SectionSettingsResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionSettingsResponseDto {

  @JsonProperty("schema_version")
  private Integer schemaVersion;

  @JsonProperty("content")
  private SectionContentSettingsDto content;

  @JsonProperty("presentation")
  private SectionPresentationSettingsDto presentation;

  @JsonProperty("navigation")
  private SectionNavigationSettingsDto navigation;

  @JsonProperty("student_experience")
  private SectionStudentExperienceSettingsDto studentExperience;

  @JsonProperty("revision")
  private Long revision;

  public SectionSettingsResponseDto schemaVersion(Integer schemaVersion) {
    this.schemaVersion = schemaVersion;
    return this;
  }

  /**
   * JSON schema version; currently only 1. Defaults to 1.
   * minimum: 1
   * maximum: 1
   * @return schemaVersion
  */
  @NotNull @Min(1) @Max(1) 
  @Schema(name = "schema_version", description = "JSON schema version; currently only 1. Defaults to 1.", required = true)
  public Integer getSchemaVersion() {
    return schemaVersion;
  }

  public void setSchemaVersion(Integer schemaVersion) {
    this.schemaVersion = schemaVersion;
  }

  public SectionSettingsResponseDto content(SectionContentSettingsDto content) {
    this.content = content;
    return this;
  }

  /**
   * Get content
   * @return content
  */
  @NotNull @Valid 
  @Schema(name = "content", required = true)
  public SectionContentSettingsDto getContent() {
    return content;
  }

  public void setContent(SectionContentSettingsDto content) {
    this.content = content;
  }

  public SectionSettingsResponseDto presentation(SectionPresentationSettingsDto presentation) {
    this.presentation = presentation;
    return this;
  }

  /**
   * Get presentation
   * @return presentation
  */
  @NotNull @Valid 
  @Schema(name = "presentation", required = true)
  public SectionPresentationSettingsDto getPresentation() {
    return presentation;
  }

  public void setPresentation(SectionPresentationSettingsDto presentation) {
    this.presentation = presentation;
  }

  public SectionSettingsResponseDto navigation(SectionNavigationSettingsDto navigation) {
    this.navigation = navigation;
    return this;
  }

  /**
   * Get navigation
   * @return navigation
  */
  @NotNull @Valid 
  @Schema(name = "navigation", required = true)
  public SectionNavigationSettingsDto getNavigation() {
    return navigation;
  }

  public void setNavigation(SectionNavigationSettingsDto navigation) {
    this.navigation = navigation;
  }

  public SectionSettingsResponseDto studentExperience(SectionStudentExperienceSettingsDto studentExperience) {
    this.studentExperience = studentExperience;
    return this;
  }

  /**
   * Get studentExperience
   * @return studentExperience
  */
  @NotNull @Valid 
  @Schema(name = "student_experience", required = true)
  public SectionStudentExperienceSettingsDto getStudentExperience() {
    return studentExperience;
  }

  public void setStudentExperience(SectionStudentExperienceSettingsDto studentExperience) {
    this.studentExperience = studentExperience;
  }

  public SectionSettingsResponseDto revision(Long revision) {
    this.revision = revision;
    return this;
  }

  /**
   * Section concurrency revision, separate from schemaVersion and never stored inside settings.
   * minimum: 0
   * @return revision
  */
  @NotNull @Min(0L) 
  @Schema(name = "revision", description = "Section concurrency revision, separate from schemaVersion and never stored inside settings.", required = true)
  public Long getRevision() {
    return revision;
  }

  public void setRevision(Long revision) {
    this.revision = revision;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionSettingsResponseDto sectionSettingsResponse = (SectionSettingsResponseDto) o;
    return Objects.equals(this.schemaVersion, sectionSettingsResponse.schemaVersion) &&
        Objects.equals(this.content, sectionSettingsResponse.content) &&
        Objects.equals(this.presentation, sectionSettingsResponse.presentation) &&
        Objects.equals(this.navigation, sectionSettingsResponse.navigation) &&
        Objects.equals(this.studentExperience, sectionSettingsResponse.studentExperience) &&
        Objects.equals(this.revision, sectionSettingsResponse.revision);
  }

  @Override
  public int hashCode() {
    return Objects.hash(schemaVersion, content, presentation, navigation, studentExperience, revision);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionSettingsResponseDto {\n");
    sb.append("    schemaVersion: ").append(toIndentedString(schemaVersion)).append("\n");
    sb.append("    content: ").append(toIndentedString(content)).append("\n");
    sb.append("    presentation: ").append(toIndentedString(presentation)).append("\n");
    sb.append("    navigation: ").append(toIndentedString(navigation)).append("\n");
    sb.append("    studentExperience: ").append(toIndentedString(studentExperience)).append("\n");
    sb.append("    revision: ").append(toIndentedString(revision)).append("\n");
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

