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
 * Editorial configuration only. PUT and creation apply defaults to omitted or null fields. PATCH preserves omitted or null fields, including within groups. Restrictions, resources, permissions, entity references and audit fields are not accepted. 
 */

@Schema(name = "SectionSettingsRequest", description = "Editorial configuration only. PUT and creation apply defaults to omitted or null fields. PATCH preserves omitted or null fields, including within groups. Restrictions, resources, permissions, entity references and audit fields are not accepted. ")
@JsonTypeName("SectionSettingsRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionSettingsRequestDto {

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

  public SectionSettingsRequestDto schemaVersion(Integer schemaVersion) {
    this.schemaVersion = schemaVersion;
    return this;
  }

  /**
   * JSON schema version; currently only 1. Defaults to 1.
   * minimum: 1
   * maximum: 1
   * @return schemaVersion
  */
  @Min(1) @Max(1) 
  @Schema(name = "schema_version", description = "JSON schema version; currently only 1. Defaults to 1.", required = false)
  public Integer getSchemaVersion() {
    return schemaVersion;
  }

  public void setSchemaVersion(Integer schemaVersion) {
    this.schemaVersion = schemaVersion;
  }

  public SectionSettingsRequestDto content(SectionContentSettingsDto content) {
    this.content = content;
    return this;
  }

  /**
   * Get content
   * @return content
  */
  @Valid 
  @Schema(name = "content", required = false)
  public SectionContentSettingsDto getContent() {
    return content;
  }

  public void setContent(SectionContentSettingsDto content) {
    this.content = content;
  }

  public SectionSettingsRequestDto presentation(SectionPresentationSettingsDto presentation) {
    this.presentation = presentation;
    return this;
  }

  /**
   * Get presentation
   * @return presentation
  */
  @Valid 
  @Schema(name = "presentation", required = false)
  public SectionPresentationSettingsDto getPresentation() {
    return presentation;
  }

  public void setPresentation(SectionPresentationSettingsDto presentation) {
    this.presentation = presentation;
  }

  public SectionSettingsRequestDto navigation(SectionNavigationSettingsDto navigation) {
    this.navigation = navigation;
    return this;
  }

  /**
   * Get navigation
   * @return navigation
  */
  @Valid 
  @Schema(name = "navigation", required = false)
  public SectionNavigationSettingsDto getNavigation() {
    return navigation;
  }

  public void setNavigation(SectionNavigationSettingsDto navigation) {
    this.navigation = navigation;
  }

  public SectionSettingsRequestDto studentExperience(SectionStudentExperienceSettingsDto studentExperience) {
    this.studentExperience = studentExperience;
    return this;
  }

  /**
   * Get studentExperience
   * @return studentExperience
  */
  @Valid 
  @Schema(name = "student_experience", required = false)
  public SectionStudentExperienceSettingsDto getStudentExperience() {
    return studentExperience;
  }

  public void setStudentExperience(SectionStudentExperienceSettingsDto studentExperience) {
    this.studentExperience = studentExperience;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionSettingsRequestDto sectionSettingsRequest = (SectionSettingsRequestDto) o;
    return Objects.equals(this.schemaVersion, sectionSettingsRequest.schemaVersion) &&
        Objects.equals(this.content, sectionSettingsRequest.content) &&
        Objects.equals(this.presentation, sectionSettingsRequest.presentation) &&
        Objects.equals(this.navigation, sectionSettingsRequest.navigation) &&
        Objects.equals(this.studentExperience, sectionSettingsRequest.studentExperience);
  }

  @Override
  public int hashCode() {
    return Objects.hash(schemaVersion, content, presentation, navigation, studentExperience);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionSettingsRequestDto {\n");
    sb.append("    schemaVersion: ").append(toIndentedString(schemaVersion)).append("\n");
    sb.append("    content: ").append(toIndentedString(content)).append("\n");
    sb.append("    presentation: ").append(toIndentedString(presentation)).append("\n");
    sb.append("    navigation: ").append(toIndentedString(navigation)).append("\n");
    sb.append("    studentExperience: ").append(toIndentedString(studentExperience)).append("\n");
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

