package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStatusColorDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.math.BigDecimal;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * UpdateAttendanceStatusRequestDto
 */

@JsonTypeName("UpdateAttendanceStatusRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class UpdateAttendanceStatusRequestDto {

  @JsonProperty("name")
  private String name;

  @JsonProperty("letter")
  private String letter;

  @JsonProperty("color")
  private AttendanceStatusColorDto color;

  @JsonProperty("value")
  private BigDecimal value;

  @JsonProperty("active")
  private Boolean active;

  public UpdateAttendanceStatusRequestDto name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Get name
   * @return name
  */
  
  @Schema(name = "name", required = false)
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public UpdateAttendanceStatusRequestDto letter(String letter) {
    this.letter = letter;
    return this;
  }

  /**
   * Get letter
   * @return letter
  */
  
  @Schema(name = "letter", required = false)
  public String getLetter() {
    return letter;
  }

  public void setLetter(String letter) {
    this.letter = letter;
  }

  public UpdateAttendanceStatusRequestDto color(AttendanceStatusColorDto color) {
    this.color = color;
    return this;
  }

  /**
   * Get color
   * @return color
  */
  @Valid 
  @Schema(name = "color", required = false)
  public AttendanceStatusColorDto getColor() {
    return color;
  }

  public void setColor(AttendanceStatusColorDto color) {
    this.color = color;
  }

  public UpdateAttendanceStatusRequestDto value(BigDecimal value) {
    this.value = value;
    return this;
  }

  /**
   * Ignored. A complementary status never changes what the attendance counts.
   * @return value
  */
  @Valid 
  @Schema(name = "value", description = "Ignored. A complementary status never changes what the attendance counts.", required = false)
  public BigDecimal getValue() {
    return value;
  }

  public void setValue(BigDecimal value) {
    this.value = value;
  }

  public UpdateAttendanceStatusRequestDto active(Boolean active) {
    this.active = active;
    return this;
  }

  /**
   * Get active
   * @return active
  */
  
  @Schema(name = "active", required = false)
  public Boolean getActive() {
    return active;
  }

  public void setActive(Boolean active) {
    this.active = active;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    UpdateAttendanceStatusRequestDto updateAttendanceStatusRequest = (UpdateAttendanceStatusRequestDto) o;
    return Objects.equals(this.name, updateAttendanceStatusRequest.name) &&
        Objects.equals(this.letter, updateAttendanceStatusRequest.letter) &&
        Objects.equals(this.color, updateAttendanceStatusRequest.color) &&
        Objects.equals(this.value, updateAttendanceStatusRequest.value) &&
        Objects.equals(this.active, updateAttendanceStatusRequest.active);
  }

  @Override
  public int hashCode() {
    return Objects.hash(name, letter, color, value, active);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class UpdateAttendanceStatusRequestDto {\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    letter: ").append(toIndentedString(letter)).append("\n");
    sb.append("    color: ").append(toIndentedString(color)).append("\n");
    sb.append("    value: ").append(toIndentedString(value)).append("\n");
    sb.append("    active: ").append(toIndentedString(active)).append("\n");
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

