package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * CreateCourseBaseRequestDto
 */

@JsonTypeName("CreateCourseBaseRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateCourseBaseRequestDto {

  @JsonProperty("institution_id")
  private UUID institutionId;

  @JsonProperty("short_name")
  private String shortName;

  @JsonProperty("name")
  private String name;

  @JsonProperty("short_description")
  private String shortDescription;

  @JsonProperty("long_description")
  private String longDescription;

  public CreateCourseBaseRequestDto institutionId(UUID institutionId) {
    this.institutionId = institutionId;
    return this;
  }

  /**
   * Get institutionId
   * @return institutionId
  */
  @NotNull @Valid 
  @Schema(name = "institution_id", required = true)
  public UUID getInstitutionId() {
    return institutionId;
  }

  public void setInstitutionId(UUID institutionId) {
    this.institutionId = institutionId;
  }

  public CreateCourseBaseRequestDto shortName(String shortName) {
    this.shortName = shortName;
    return this;
  }

  /**
   * Get shortName
   * @return shortName
  */
  @Size(min = 0, max = 50) 
  @Schema(name = "short_name", required = false)
  public String getShortName() {
    return shortName;
  }

  public void setShortName(String shortName) {
    this.shortName = shortName;
  }

  public CreateCourseBaseRequestDto name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Get name
   * @return name
  */
  @NotNull @Size(min = 1, max = 200) 
  @Schema(name = "name", required = true)
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public CreateCourseBaseRequestDto shortDescription(String shortDescription) {
    this.shortDescription = shortDescription;
    return this;
  }

  /**
   * Get shortDescription
   * @return shortDescription
  */
  @Size(min = 0, max = 150) 
  @Schema(name = "short_description", required = false)
  public String getShortDescription() {
    return shortDescription;
  }

  public void setShortDescription(String shortDescription) {
    this.shortDescription = shortDescription;
  }

  public CreateCourseBaseRequestDto longDescription(String longDescription) {
    this.longDescription = longDescription;
    return this;
  }

  /**
   * Get longDescription
   * @return longDescription
  */
  @Size(min = 0, max = 1500) 
  @Schema(name = "long_description", required = false)
  public String getLongDescription() {
    return longDescription;
  }

  public void setLongDescription(String longDescription) {
    this.longDescription = longDescription;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateCourseBaseRequestDto createCourseBaseRequest = (CreateCourseBaseRequestDto) o;
    return Objects.equals(this.institutionId, createCourseBaseRequest.institutionId) &&
        Objects.equals(this.shortName, createCourseBaseRequest.shortName) &&
        Objects.equals(this.name, createCourseBaseRequest.name) &&
        Objects.equals(this.shortDescription, createCourseBaseRequest.shortDescription) &&
        Objects.equals(this.longDescription, createCourseBaseRequest.longDescription);
  }

  @Override
  public int hashCode() {
    return Objects.hash(institutionId, shortName, name, shortDescription, longDescription);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateCourseBaseRequestDto {\n");
    sb.append("    institutionId: ").append(toIndentedString(institutionId)).append("\n");
    sb.append("    shortName: ").append(toIndentedString(shortName)).append("\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    shortDescription: ").append(toIndentedString(shortDescription)).append("\n");
    sb.append("    longDescription: ").append(toIndentedString(longDescription)).append("\n");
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

