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
 * CreateAttendanceStatusRequestDto
 */

@JsonTypeName("CreateAttendanceStatusRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CreateAttendanceStatusRequestDto {

  @JsonProperty("name")
  private String name;

  @JsonProperty("letter")
  private String letter;

  @JsonProperty("color")
  private AttendanceStatusColorDto color;

  @JsonProperty("value")
  private BigDecimal value;

  public CreateAttendanceStatusRequestDto name(String name) {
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

  public CreateAttendanceStatusRequestDto letter(String letter) {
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

  public CreateAttendanceStatusRequestDto color(AttendanceStatusColorDto color) {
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

  public CreateAttendanceStatusRequestDto value(BigDecimal value) {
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

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CreateAttendanceStatusRequestDto createAttendanceStatusRequest = (CreateAttendanceStatusRequestDto) o;
    return Objects.equals(this.name, createAttendanceStatusRequest.name) &&
        Objects.equals(this.letter, createAttendanceStatusRequest.letter) &&
        Objects.equals(this.color, createAttendanceStatusRequest.color) &&
        Objects.equals(this.value, createAttendanceStatusRequest.value);
  }

  @Override
  public int hashCode() {
    return Objects.hash(name, letter, color, value);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CreateAttendanceStatusRequestDto {\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    letter: ").append(toIndentedString(letter)).append("\n");
    sb.append("    color: ").append(toIndentedString(color)).append("\n");
    sb.append("    value: ").append(toIndentedString(value)).append("\n");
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

