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
 * SectionContentSettingsDto
 */

@JsonTypeName("SectionContentSettings")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionContentSettingsDto {

  /**
   * Defaults to HTML. PLAIN_TEXT must be rendered as text, never as HTML. MARKDOWN is stored as text and must be rendered sanitized, never as raw HTML.
   */
  public enum FormatEnum {
    HTML("HTML"),
    
    PLAIN_TEXT("PLAIN_TEXT"),
    
    MARKDOWN("MARKDOWN");

    private String value;

    FormatEnum(String value) {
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
    public static FormatEnum fromValue(String value) {
      for (FormatEnum b : FormatEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("format")
  private FormatEnum format;

  @JsonProperty("html")
  private String html;

  public SectionContentSettingsDto format(FormatEnum format) {
    this.format = format;
    return this;
  }

  /**
   * Defaults to HTML. PLAIN_TEXT must be rendered as text, never as HTML. MARKDOWN is stored as text and must be rendered sanitized, never as raw HTML.
   * @return format
  */
  
  @Schema(name = "format", description = "Defaults to HTML. PLAIN_TEXT must be rendered as text, never as HTML. MARKDOWN is stored as text and must be rendered sanitized, never as raw HTML.", required = false)
  public FormatEnum getFormat() {
    return format;
  }

  public void setFormat(FormatEnum format) {
    this.format = format;
  }

  public SectionContentSettingsDto html(String html) {
    this.html = html;
    return this;
  }

  /**
   * Defaults to empty. Holds text for PLAIN_TEXT and MARKDOWN, and sanitized markup for HTML. MARKDOWN is stored as text and must be rendered sanitized, never as raw HTML. HTML allows headings, paragraphs, lists, tables, safe links and whitelisted inline style attributes. Scripts, event handlers, style elements, iframes and embedded resources are removed. Data URLs are rejected. 
   * @return html
  */
  @Size(max = 100000) 
  @Schema(name = "html", description = "Defaults to empty. Holds text for PLAIN_TEXT and MARKDOWN, and sanitized markup for HTML. MARKDOWN is stored as text and must be rendered sanitized, never as raw HTML. HTML allows headings, paragraphs, lists, tables, safe links and whitelisted inline style attributes. Scripts, event handlers, style elements, iframes and embedded resources are removed. Data URLs are rejected. ", required = false)
  public String getHtml() {
    return html;
  }

  public void setHtml(String html) {
    this.html = html;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionContentSettingsDto sectionContentSettings = (SectionContentSettingsDto) o;
    return Objects.equals(this.format, sectionContentSettings.format) &&
        Objects.equals(this.html, sectionContentSettings.html);
  }

  @Override
  public int hashCode() {
    return Objects.hash(format, html);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionContentSettingsDto {\n");
    sb.append("    format: ").append(toIndentedString(format)).append("\n");
    sb.append("    html: ").append(toIndentedString(html)).append("\n");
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

