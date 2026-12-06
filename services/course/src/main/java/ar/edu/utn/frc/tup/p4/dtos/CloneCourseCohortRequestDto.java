package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CloneCourseCohortRequestDto
 */

@JsonTypeName("CloneCourseCohortRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CloneCourseCohortRequestDto {

  @JsonProperty("start_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate startDate;

  @JsonProperty("end_date")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate endDate;

  @JsonProperty("name")
  private String name;

  @JsonProperty("settings")
  private Object settings;

  @JsonProperty("inherit_settings")
  private Boolean inheritSettings = true;

  @JsonProperty("inherit_modality")
  private Boolean inheritModality = true;

  @JsonProperty("inherit_schedule")
  private Boolean inheritSchedule = true;

  @JsonProperty("inherit_capacity")
  private Boolean inheritCapacity = true;

  @JsonProperty("inherit_description")
  private Boolean inheritDescription = true;

  @JsonProperty("inherit_color")
  private Boolean inheritColor = true;

  @JsonProperty("inherit_tags")
  private Boolean inheritTags = true;

  @JsonProperty("inherit_visibility")
  private Boolean inheritVisibility = true;

  @JsonProperty("inherit_professors")
  private Boolean inheritProfessors = true;

  @JsonProperty("inherit_sections")
  private Boolean inheritSections = true;

  @JsonProperty("inherit_materials")
  private Boolean inheritMaterials = true;

  @JsonProperty("inherit_restrictions")
  private Boolean inheritRestrictions = true;

  @JsonProperty("professors")
  @Valid
  private List<CohortProfessorAssignmentDto> professors = null;

  @JsonProperty("organization")
  private String organization;

  @JsonProperty("git_organization")
  private String gitOrganization;

  public CloneCourseCohortRequestDto startDate(LocalDate startDate) {
    this.startDate = startDate;
    return this;
  }

  /**
   * Get startDate
   * @return startDate
  */
  @NotNull @Valid 
  @Schema(name = "start_date", required = true)
  public LocalDate getStartDate() {
    return startDate;
  }

  public void setStartDate(LocalDate startDate) {
    this.startDate = startDate;
  }

  public CloneCourseCohortRequestDto endDate(LocalDate endDate) {
    this.endDate = endDate;
    return this;
  }

  /**
   * Get endDate
   * @return endDate
  */
  @NotNull @Valid 
  @Schema(name = "end_date", required = true)
  public LocalDate getEndDate() {
    return endDate;
  }

  public void setEndDate(LocalDate endDate) {
    this.endDate = endDate;
  }

  public CloneCourseCohortRequestDto name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Optional display name for the new cloned cohort (saved in settings)
   * @return name
  */
  @NotNull @Size(max = 100) 
  @Schema(name = "name", description = "Optional display name for the new cloned cohort (saved in settings)", required = true)
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public CloneCourseCohortRequestDto settings(Object settings) {
    this.settings = settings;
    return this;
  }

  /**
   * Optional settings override or addition
   * @return settings
  */
  
  @Schema(name = "settings", description = "Optional settings override or addition", required = false)
  public Object getSettings() {
    return settings;
  }

  public void setSettings(Object settings) {
    this.settings = settings;
  }

  public CloneCourseCohortRequestDto inheritSettings(Boolean inheritSettings) {
    this.inheritSettings = inheritSettings;
    return this;
  }

  /**
   * Whether to inherit general configuration from origin cohort
   * @return inheritSettings
  */
  
  @Schema(name = "inherit_settings", description = "Whether to inherit general configuration from origin cohort", required = false)
  public Boolean getInheritSettings() {
    return inheritSettings;
  }

  public void setInheritSettings(Boolean inheritSettings) {
    this.inheritSettings = inheritSettings;
  }

  public CloneCourseCohortRequestDto inheritModality(Boolean inheritModality) {
    this.inheritModality = inheritModality;
    return this;
  }

  /**
   * Whether to inherit the modality from the origin cohort
   * @return inheritModality
  */
  
  @Schema(name = "inherit_modality", description = "Whether to inherit the modality from the origin cohort", required = false)
  public Boolean getInheritModality() {
    return inheritModality;
  }

  public void setInheritModality(Boolean inheritModality) {
    this.inheritModality = inheritModality;
  }

  public CloneCourseCohortRequestDto inheritSchedule(Boolean inheritSchedule) {
    this.inheritSchedule = inheritSchedule;
    return this;
  }

  /**
   * Whether to inherit schedule and classroom settings
   * @return inheritSchedule
  */
  
  @Schema(name = "inherit_schedule", description = "Whether to inherit schedule and classroom settings", required = false)
  public Boolean getInheritSchedule() {
    return inheritSchedule;
  }

  public void setInheritSchedule(Boolean inheritSchedule) {
    this.inheritSchedule = inheritSchedule;
  }

  public CloneCourseCohortRequestDto inheritCapacity(Boolean inheritCapacity) {
    this.inheritCapacity = inheritCapacity;
    return this;
  }

  /**
   * Whether to inherit capacity and enrollment deadline settings
   * @return inheritCapacity
  */
  
  @Schema(name = "inherit_capacity", description = "Whether to inherit capacity and enrollment deadline settings", required = false)
  public Boolean getInheritCapacity() {
    return inheritCapacity;
  }

  public void setInheritCapacity(Boolean inheritCapacity) {
    this.inheritCapacity = inheritCapacity;
  }

  public CloneCourseCohortRequestDto inheritDescription(Boolean inheritDescription) {
    this.inheritDescription = inheritDescription;
    return this;
  }

  /**
   * Whether to inherit the cohort description
   * @return inheritDescription
  */
  
  @Schema(name = "inherit_description", description = "Whether to inherit the cohort description", required = false)
  public Boolean getInheritDescription() {
    return inheritDescription;
  }

  public void setInheritDescription(Boolean inheritDescription) {
    this.inheritDescription = inheritDescription;
  }

  public CloneCourseCohortRequestDto inheritColor(Boolean inheritColor) {
    this.inheritColor = inheritColor;
    return this;
  }

  /**
   * Whether to inherit the cohort color
   * @return inheritColor
  */
  
  @Schema(name = "inherit_color", description = "Whether to inherit the cohort color", required = false)
  public Boolean getInheritColor() {
    return inheritColor;
  }

  public void setInheritColor(Boolean inheritColor) {
    this.inheritColor = inheritColor;
  }

  public CloneCourseCohortRequestDto inheritTags(Boolean inheritTags) {
    this.inheritTags = inheritTags;
    return this;
  }

  /**
   * Whether to inherit the cohort tags
   * @return inheritTags
  */
  
  @Schema(name = "inherit_tags", description = "Whether to inherit the cohort tags", required = false)
  public Boolean getInheritTags() {
    return inheritTags;
  }

  public void setInheritTags(Boolean inheritTags) {
    this.inheritTags = inheritTags;
  }

  public CloneCourseCohortRequestDto inheritVisibility(Boolean inheritVisibility) {
    this.inheritVisibility = inheritVisibility;
    return this;
  }

  /**
   * Whether to inherit the course visibility
   * @return inheritVisibility
  */
  
  @Schema(name = "inherit_visibility", description = "Whether to inherit the course visibility", required = false)
  public Boolean getInheritVisibility() {
    return inheritVisibility;
  }

  public void setInheritVisibility(Boolean inheritVisibility) {
    this.inheritVisibility = inheritVisibility;
  }

  public CloneCourseCohortRequestDto inheritProfessors(Boolean inheritProfessors) {
    this.inheritProfessors = inheritProfessors;
    return this;
  }

  /**
   * Whether to copy assigned professors from origin cohort
   * @return inheritProfessors
  */
  
  @Schema(name = "inherit_professors", description = "Whether to copy assigned professors from origin cohort", required = false)
  public Boolean getInheritProfessors() {
    return inheritProfessors;
  }

  public void setInheritProfessors(Boolean inheritProfessors) {
    this.inheritProfessors = inheritProfessors;
  }

  public CloneCourseCohortRequestDto inheritSections(Boolean inheritSections) {
    this.inheritSections = inheritSections;
    return this;
  }

  /**
   * Whether to clone course sections and activities from origin cohort
   * @return inheritSections
  */
  
  @Schema(name = "inherit_sections", description = "Whether to clone course sections and activities from origin cohort", required = false)
  public Boolean getInheritSections() {
    return inheritSections;
  }

  public void setInheritSections(Boolean inheritSections) {
    this.inheritSections = inheritSections;
  }

  public CloneCourseCohortRequestDto inheritMaterials(Boolean inheritMaterials) {
    this.inheritMaterials = inheritMaterials;
    return this;
  }

  /** Whether to clone section materials as independent content records and storage objects. */
  @Schema(name = "inherit_materials", description = "Whether to clone section materials as independent records and storage objects", required = false)
  public Boolean getInheritMaterials() {
    return inheritMaterials;
  }

  public void setInheritMaterials(Boolean inheritMaterials) {
    this.inheritMaterials = inheritMaterials;
  }

  public CloneCourseCohortRequestDto inheritRestrictions(Boolean inheritRestrictions) {
    this.inheritRestrictions = inheritRestrictions;
    return this;
  }

  /**
   * Whether to clone access restrictions on sections and activities
   * @return inheritRestrictions
  */
  
  @Schema(name = "inherit_restrictions", description = "Whether to clone access restrictions on sections and activities", required = false)
  public Boolean getInheritRestrictions() {
    return inheritRestrictions;
  }

  public void setInheritRestrictions(Boolean inheritRestrictions) {
    this.inheritRestrictions = inheritRestrictions;
  }

  public CloneCourseCohortRequestDto professors(List<CohortProfessorAssignmentDto> professors) {
    this.professors = professors;
    return this;
  }

  public CloneCourseCohortRequestDto addProfessorsItem(CohortProfessorAssignmentDto professorsItem) {
    if (this.professors == null) {
      this.professors = new ArrayList<>();
    }
    this.professors.add(professorsItem);
    return this;
  }

  /**
   * Optional custom professor assignments to apply
   * @return professors
  */
  @Valid 
  @Schema(name = "professors", description = "Optional custom professor assignments to apply", required = false)
  public List<CohortProfessorAssignmentDto> getProfessors() {
    return professors;
  }

  public void setProfessors(List<CohortProfessorAssignmentDto> professors) {
    this.professors = professors;
  }

  public CloneCourseCohortRequestDto organization(String organization) {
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

  public CloneCourseCohortRequestDto gitOrganization(String gitOrganization) {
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

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CloneCourseCohortRequestDto cloneCourseCohortRequest = (CloneCourseCohortRequestDto) o;
    return Objects.equals(this.startDate, cloneCourseCohortRequest.startDate) &&
        Objects.equals(this.endDate, cloneCourseCohortRequest.endDate) &&
        Objects.equals(this.name, cloneCourseCohortRequest.name) &&
        Objects.equals(this.settings, cloneCourseCohortRequest.settings) &&
        Objects.equals(this.inheritSettings, cloneCourseCohortRequest.inheritSettings) &&
        Objects.equals(this.inheritModality, cloneCourseCohortRequest.inheritModality) &&
        Objects.equals(this.inheritSchedule, cloneCourseCohortRequest.inheritSchedule) &&
        Objects.equals(this.inheritCapacity, cloneCourseCohortRequest.inheritCapacity) &&
        Objects.equals(this.inheritDescription, cloneCourseCohortRequest.inheritDescription) &&
        Objects.equals(this.inheritColor, cloneCourseCohortRequest.inheritColor) &&
        Objects.equals(this.inheritTags, cloneCourseCohortRequest.inheritTags) &&
        Objects.equals(this.inheritVisibility, cloneCourseCohortRequest.inheritVisibility) &&
        Objects.equals(this.inheritProfessors, cloneCourseCohortRequest.inheritProfessors) &&
        Objects.equals(this.inheritSections, cloneCourseCohortRequest.inheritSections) &&
        Objects.equals(this.inheritMaterials, cloneCourseCohortRequest.inheritMaterials) &&
        Objects.equals(this.inheritRestrictions, cloneCourseCohortRequest.inheritRestrictions) &&
        Objects.equals(this.professors, cloneCourseCohortRequest.professors) &&
        Objects.equals(this.organization, cloneCourseCohortRequest.organization) &&
        Objects.equals(this.gitOrganization, cloneCourseCohortRequest.gitOrganization);
  }

  @Override
  public int hashCode() {
    return Objects.hash(startDate, endDate, name, settings, inheritSettings, inheritModality, inheritSchedule, inheritCapacity, inheritDescription, inheritColor, inheritTags, inheritVisibility, inheritProfessors, inheritSections, inheritMaterials, inheritRestrictions, professors, organization, gitOrganization);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CloneCourseCohortRequestDto {\n");
    sb.append("    startDate: ").append(toIndentedString(startDate)).append("\n");
    sb.append("    endDate: ").append(toIndentedString(endDate)).append("\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    settings: ").append(toIndentedString(settings)).append("\n");
    sb.append("    inheritSettings: ").append(toIndentedString(inheritSettings)).append("\n");
    sb.append("    inheritModality: ").append(toIndentedString(inheritModality)).append("\n");
    sb.append("    inheritSchedule: ").append(toIndentedString(inheritSchedule)).append("\n");
    sb.append("    inheritCapacity: ").append(toIndentedString(inheritCapacity)).append("\n");
    sb.append("    inheritDescription: ").append(toIndentedString(inheritDescription)).append("\n");
    sb.append("    inheritColor: ").append(toIndentedString(inheritColor)).append("\n");
    sb.append("    inheritTags: ").append(toIndentedString(inheritTags)).append("\n");
    sb.append("    inheritVisibility: ").append(toIndentedString(inheritVisibility)).append("\n");
    sb.append("    inheritProfessors: ").append(toIndentedString(inheritProfessors)).append("\n");
    sb.append("    inheritSections: ").append(toIndentedString(inheritSections)).append("\n");
    sb.append("    inheritMaterials: ").append(toIndentedString(inheritMaterials)).append("\n");
    sb.append("    inheritRestrictions: ").append(toIndentedString(inheritRestrictions)).append("\n");
    sb.append("    professors: ").append(toIndentedString(professors)).append("\n");
    sb.append("    organization: ").append(toIndentedString(organization)).append("\n");
    sb.append("    gitOrganization: ").append(toIndentedString(gitOrganization)).append("\n");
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

