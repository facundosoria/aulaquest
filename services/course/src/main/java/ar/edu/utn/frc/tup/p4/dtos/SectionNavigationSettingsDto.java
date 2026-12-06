package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonValue;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * SectionNavigationSettingsDto
 */

@JsonTypeName("SectionNavigationSettings")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionNavigationSettingsDto {

  @JsonProperty("display_in_course_index")
  private Boolean displayInCourseIndex;

  /**
   * Defaults to INLINE.
   */
  public enum OpenModeEnum {
    INLINE("INLINE"),
    
    SEPARATE_PAGE("SEPARATE_PAGE");

    private String value;

    OpenModeEnum(String value) {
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
    public static OpenModeEnum fromValue(String value) {
      for (OpenModeEnum b : OpenModeEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("open_mode")
  private OpenModeEnum openMode;

  @JsonProperty("permalink_enabled")
  private Boolean permalinkEnabled;

  public SectionNavigationSettingsDto displayInCourseIndex(Boolean displayInCourseIndex) {
    this.displayInCourseIndex = displayInCourseIndex;
    return this;
  }

  /**
   * Defaults to true; presentation only, not an access permission.
   * @return displayInCourseIndex
  */
  
  @Schema(name = "display_in_course_index", description = "Defaults to true; presentation only, not an access permission.", required = false)
  public Boolean getDisplayInCourseIndex() {
    return displayInCourseIndex;
  }

  public void setDisplayInCourseIndex(Boolean displayInCourseIndex) {
    this.displayInCourseIndex = displayInCourseIndex;
  }

  public SectionNavigationSettingsDto openMode(OpenModeEnum openMode) {
    this.openMode = openMode;
    return this;
  }

  /**
   * Defaults to INLINE.
   * @return openMode
  */
  
  @Schema(name = "open_mode", description = "Defaults to INLINE.", required = false)
  public OpenModeEnum getOpenMode() {
    return openMode;
  }

  public void setOpenMode(OpenModeEnum openMode) {
    this.openMode = openMode;
  }

  public SectionNavigationSettingsDto permalinkEnabled(Boolean permalinkEnabled) {
    this.permalinkEnabled = permalinkEnabled;
    return this;
  }

  /**
   * Defaults to true.
   * @return permalinkEnabled
  */
  
  @Schema(name = "permalink_enabled", description = "Defaults to true.", required = false)
  public Boolean getPermalinkEnabled() {
    return permalinkEnabled;
  }

  public void setPermalinkEnabled(Boolean permalinkEnabled) {
    this.permalinkEnabled = permalinkEnabled;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionNavigationSettingsDto sectionNavigationSettings = (SectionNavigationSettingsDto) o;
    return Objects.equals(this.displayInCourseIndex, sectionNavigationSettings.displayInCourseIndex) &&
        Objects.equals(this.openMode, sectionNavigationSettings.openMode) &&
        Objects.equals(this.permalinkEnabled, sectionNavigationSettings.permalinkEnabled);
  }

  @Override
  public int hashCode() {
    return Objects.hash(displayInCourseIndex, openMode, permalinkEnabled);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionNavigationSettingsDto {\n");
    sb.append("    displayInCourseIndex: ").append(toIndentedString(displayInCourseIndex)).append("\n");
    sb.append("    openMode: ").append(toIndentedString(openMode)).append("\n");
    sb.append("    permalinkEnabled: ").append(toIndentedString(permalinkEnabled)).append("\n");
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

