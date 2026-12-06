package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStatusColorDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * AttendanceStatusDto
 */

@JsonTypeName("AttendanceStatus")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceStatusDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("code")
  private String code;

  @JsonProperty("name")
  private String name;

  @JsonProperty("letter")
  private String letter;

  @JsonProperty("color")
  private AttendanceStatusColorDto color;

  @JsonProperty("value")
  private BigDecimal value;

  @JsonProperty("system_defined")
  private Boolean systemDefined;

  @JsonProperty("active")
  private Boolean active;

  @JsonProperty("sort_order")
  private Integer sortOrder;

  public AttendanceStatusDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @NotNull @Valid 
  @Schema(name = "id", required = true)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public AttendanceStatusDto code(String code) {
    this.code = code;
    return this;
  }

  /**
   * Get code
   * @return code
  */
  @NotNull 
  @Schema(name = "code", required = true)
  public String getCode() {
    return code;
  }

  public void setCode(String code) {
    this.code = code;
  }

  public AttendanceStatusDto name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Get name
   * @return name
  */
  @NotNull 
  @Schema(name = "name", required = true)
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public AttendanceStatusDto letter(String letter) {
    this.letter = letter;
    return this;
  }

  /**
   * Get letter
   * @return letter
  */
  @NotNull 
  @Schema(name = "letter", required = true)
  public String getLetter() {
    return letter;
  }

  public void setLetter(String letter) {
    this.letter = letter;
  }

  public AttendanceStatusDto color(AttendanceStatusColorDto color) {
    this.color = color;
    return this;
  }

  /**
   * Get color
   * @return color
  */
  @NotNull @Valid 
  @Schema(name = "color", required = true)
  public AttendanceStatusColorDto getColor() {
    return color;
  }

  public void setColor(AttendanceStatusColorDto color) {
    this.color = color;
  }

  public AttendanceStatusDto value(BigDecimal value) {
    this.value = value;
    return this;
  }

  /**
   * How much the status counts as attendance, from 0 (absence) to 1 (full).
   * @return value
  */
  @NotNull @Valid 
  @Schema(name = "value", description = "How much the status counts as attendance, from 0 (absence) to 1 (full).", required = true)
  public BigDecimal getValue() {
    return value;
  }

  public void setValue(BigDecimal value) {
    this.value = value;
  }

  public AttendanceStatusDto systemDefined(Boolean systemDefined) {
    this.systemDefined = systemDefined;
    return this;
  }

  /**
   * Get systemDefined
   * @return systemDefined
  */
  @NotNull 
  @Schema(name = "system_defined", required = true)
  public Boolean getSystemDefined() {
    return systemDefined;
  }

  public void setSystemDefined(Boolean systemDefined) {
    this.systemDefined = systemDefined;
  }

  public AttendanceStatusDto active(Boolean active) {
    this.active = active;
    return this;
  }

  /**
   * Get active
   * @return active
  */
  @NotNull 
  @Schema(name = "active", required = true)
  public Boolean getActive() {
    return active;
  }

  public void setActive(Boolean active) {
    this.active = active;
  }

  public AttendanceStatusDto sortOrder(Integer sortOrder) {
    this.sortOrder = sortOrder;
    return this;
  }

  /**
   * Get sortOrder
   * @return sortOrder
  */
  @NotNull 
  @Schema(name = "sort_order", required = true)
  public Integer getSortOrder() {
    return sortOrder;
  }

  public void setSortOrder(Integer sortOrder) {
    this.sortOrder = sortOrder;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceStatusDto attendanceStatus = (AttendanceStatusDto) o;
    return Objects.equals(this.id, attendanceStatus.id) &&
        Objects.equals(this.code, attendanceStatus.code) &&
        Objects.equals(this.name, attendanceStatus.name) &&
        Objects.equals(this.letter, attendanceStatus.letter) &&
        Objects.equals(this.color, attendanceStatus.color) &&
        Objects.equals(this.value, attendanceStatus.value) &&
        Objects.equals(this.systemDefined, attendanceStatus.systemDefined) &&
        Objects.equals(this.active, attendanceStatus.active) &&
        Objects.equals(this.sortOrder, attendanceStatus.sortOrder);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, code, name, letter, color, value, systemDefined, active, sortOrder);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceStatusDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    code: ").append(toIndentedString(code)).append("\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    letter: ").append(toIndentedString(letter)).append("\n");
    sb.append("    color: ").append(toIndentedString(color)).append("\n");
    sb.append("    value: ").append(toIndentedString(value)).append("\n");
    sb.append("    systemDefined: ").append(toIndentedString(systemDefined)).append("\n");
    sb.append("    active: ").append(toIndentedString(active)).append("\n");
    sb.append("    sortOrder: ").append(toIndentedString(sortOrder)).append("\n");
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

