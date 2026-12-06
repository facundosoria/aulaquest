package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertLevelDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertTypeDto;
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
 * Level and visibility of one type of suspicion alert.
 */

@Schema(name = "AttendanceAlertRule", description = "Level and visibility of one type of suspicion alert.")
@JsonTypeName("AttendanceAlertRule")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class AttendanceAlertRuleDto {

  @JsonProperty("type")
  private AttendanceAlertTypeDto type;

  @JsonProperty("level")
  private AttendanceAlertLevelDto level;

  @JsonProperty("visible")
  private Boolean visible;

  public AttendanceAlertRuleDto type(AttendanceAlertTypeDto type) {
    this.type = type;
    return this;
  }

  /**
   * Get type
   * @return type
  */
  @NotNull @Valid 
  @Schema(name = "type", required = true)
  public AttendanceAlertTypeDto getType() {
    return type;
  }

  public void setType(AttendanceAlertTypeDto type) {
    this.type = type;
  }

  public AttendanceAlertRuleDto level(AttendanceAlertLevelDto level) {
    this.level = level;
    return this;
  }

  /**
   * Get level
   * @return level
  */
  @NotNull @Valid 
  @Schema(name = "level", required = true)
  public AttendanceAlertLevelDto getLevel() {
    return level;
  }

  public void setLevel(AttendanceAlertLevelDto level) {
    this.level = level;
  }

  public AttendanceAlertRuleDto visible(Boolean visible) {
    this.visible = visible;
    return this;
  }

  /**
   * Get visible
   * @return visible
  */
  @NotNull 
  @Schema(name = "visible", required = true)
  public Boolean getVisible() {
    return visible;
  }

  public void setVisible(Boolean visible) {
    this.visible = visible;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    AttendanceAlertRuleDto attendanceAlertRule = (AttendanceAlertRuleDto) o;
    return Objects.equals(this.type, attendanceAlertRule.type) &&
        Objects.equals(this.level, attendanceAlertRule.level) &&
        Objects.equals(this.visible, attendanceAlertRule.visible);
  }

  @Override
  public int hashCode() {
    return Objects.hash(type, level, visible);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class AttendanceAlertRuleDto {\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    level: ").append(toIndentedString(level)).append("\n");
    sb.append("    visible: ").append(toIndentedString(visible)).append("\n");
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

