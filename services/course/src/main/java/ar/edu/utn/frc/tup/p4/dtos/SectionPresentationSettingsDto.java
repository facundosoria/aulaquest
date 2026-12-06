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
 * SectionPresentationSettingsDto
 */

@JsonTypeName("SectionPresentationSettings")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionPresentationSettingsDto {

  /**
   * Defaults to CARD.
   */
  public enum DisplayStyleEnum {
    CARD("CARD"),
    
    BANNER("BANNER"),
    
    COMPACT("COMPACT"),

    PAINTED("PAINTED");

    private String value;

    DisplayStyleEnum(String value) {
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
    public static DisplayStyleEnum fromValue(String value) {
      for (DisplayStyleEnum b : DisplayStyleEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("display_style")
  private DisplayStyleEnum displayStyle;

  @JsonProperty("accent_color")
  private String accentColor;

  @JsonProperty("icon")
  private String icon;

  @JsonProperty("collapsed_by_default")
  private Boolean collapsedByDefault;

  @JsonProperty("collapsible")
  private Boolean collapsible;

  @JsonProperty("show_description")
  private Boolean showDescription;

  @JsonProperty("show_activity_count")
  private Boolean showActivityCount;

  public SectionPresentationSettingsDto displayStyle(DisplayStyleEnum displayStyle) {
    this.displayStyle = displayStyle;
    return this;
  }

  /**
   * Defaults to CARD.
   * @return displayStyle
  */
  
  @Schema(name = "display_style", description = "Defaults to CARD.", required = false)
  public DisplayStyleEnum getDisplayStyle() {
    return displayStyle;
  }

  public void setDisplayStyle(DisplayStyleEnum displayStyle) {
    this.displayStyle = displayStyle;
  }

  public SectionPresentationSettingsDto accentColor(String accentColor) {
    this.accentColor = accentColor;
    return this;
  }

  /**
   * Six-digit hexadecimal color. Defaults to '#00E5FF'.
   * @return accentColor
  */
  @Pattern(regexp = "^#[0-9a-fA-F]{6}$") 
  @Schema(name = "accent_color", description = "Six-digit hexadecimal color. Defaults to '#00E5FF'.", required = false)
  public String getAccentColor() {
    return accentColor;
  }

  public void setAccentColor(String accentColor) {
    this.accentColor = accentColor;
  }

  public SectionPresentationSettingsDto icon(String icon) {
    this.icon = icon;
    return this;
  }

  /**
   * Icon name, never markup or a URL. Defaults to book.
   * @return icon
  */
  @Pattern(regexp = "^[a-z][a-z0-9-]{0,63}$") @Size(max = 64) 
  @Schema(name = "icon", description = "Icon name, never markup or a URL. Defaults to book.", required = false)
  public String getIcon() {
    return icon;
  }

  public void setIcon(String icon) {
    this.icon = icon;
  }

  public SectionPresentationSettingsDto collapsedByDefault(Boolean collapsedByDefault) {
    this.collapsedByDefault = collapsedByDefault;
    return this;
  }

  /**
   * Defaults to true, or to false when collapsible is false. Cannot be true when collapsible is false.
   * @return collapsedByDefault
  */
  
  @Schema(name = "collapsed_by_default", description = "Defaults to true, or to false when collapsible is false. Cannot be true when collapsible is false.", required = false)
  public Boolean getCollapsedByDefault() {
    return collapsedByDefault;
  }

  public void setCollapsedByDefault(Boolean collapsedByDefault) {
    this.collapsedByDefault = collapsedByDefault;
  }

  public SectionPresentationSettingsDto collapsible(Boolean collapsible) {
    this.collapsible = collapsible;
    return this;
  }

  /**
   * Defaults to true.
   * @return collapsible
  */
  
  @Schema(name = "collapsible", description = "Defaults to true.", required = false)
  public Boolean getCollapsible() {
    return collapsible;
  }

  public void setCollapsible(Boolean collapsible) {
    this.collapsible = collapsible;
  }

  public SectionPresentationSettingsDto showDescription(Boolean showDescription) {
    this.showDescription = showDescription;
    return this;
  }

  /**
   * Defaults to true.
   * @return showDescription
  */
  
  @Schema(name = "show_description", description = "Defaults to true.", required = false)
  public Boolean getShowDescription() {
    return showDescription;
  }

  public void setShowDescription(Boolean showDescription) {
    this.showDescription = showDescription;
  }

  public SectionPresentationSettingsDto showActivityCount(Boolean showActivityCount) {
    this.showActivityCount = showActivityCount;
    return this;
  }

  /**
   * Defaults to true.
   * @return showActivityCount
  */
  
  @Schema(name = "show_activity_count", description = "Defaults to true.", required = false)
  public Boolean getShowActivityCount() {
    return showActivityCount;
  }

  public void setShowActivityCount(Boolean showActivityCount) {
    this.showActivityCount = showActivityCount;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionPresentationSettingsDto sectionPresentationSettings = (SectionPresentationSettingsDto) o;
    return Objects.equals(this.displayStyle, sectionPresentationSettings.displayStyle) &&
        Objects.equals(this.accentColor, sectionPresentationSettings.accentColor) &&
        Objects.equals(this.icon, sectionPresentationSettings.icon) &&
        Objects.equals(this.collapsedByDefault, sectionPresentationSettings.collapsedByDefault) &&
        Objects.equals(this.collapsible, sectionPresentationSettings.collapsible) &&
        Objects.equals(this.showDescription, sectionPresentationSettings.showDescription) &&
        Objects.equals(this.showActivityCount, sectionPresentationSettings.showActivityCount);
  }

  @Override
  public int hashCode() {
    return Objects.hash(displayStyle, accentColor, icon, collapsedByDefault, collapsible, showDescription, showActivityCount);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionPresentationSettingsDto {\n");
    sb.append("    displayStyle: ").append(toIndentedString(displayStyle)).append("\n");
    sb.append("    accentColor: ").append(toIndentedString(accentColor)).append("\n");
    sb.append("    icon: ").append(toIndentedString(icon)).append("\n");
    sb.append("    collapsedByDefault: ").append(toIndentedString(collapsedByDefault)).append("\n");
    sb.append("    collapsible: ").append(toIndentedString(collapsible)).append("\n");
    sb.append("    showDescription: ").append(toIndentedString(showDescription)).append("\n");
    sb.append("    showActivityCount: ").append(toIndentedString(showActivityCount)).append("\n");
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

