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
 * CourseContentRepositoryEntryDto
 */

@JsonTypeName("CourseContentRepositoryEntry")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseContentRepositoryEntryDto {

  @JsonProperty("name")
  private String name;

  @JsonProperty("path")
  private String path;

  /**
   * Gets or Sets type
   */
  public enum TypeEnum {
    FILE("FILE"),
    
    DIRECTORY("DIRECTORY");

    private String value;

    TypeEnum(String value) {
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
    public static TypeEnum fromValue(String value) {
      for (TypeEnum b : TypeEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("type")
  private TypeEnum type;

  @JsonProperty("size")
  private Long size;

  public CourseContentRepositoryEntryDto name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Last segment of the path.
   * @return name
  */
  @NotNull 
  @Schema(name = "name", description = "Last segment of the path.", required = true)
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public CourseContentRepositoryEntryDto path(String path) {
    this.path = path;
    return this;
  }

  /**
   * Path from the root of the repository.
   * @return path
  */
  @NotNull 
  @Schema(name = "path", description = "Path from the root of the repository.", required = true)
  public String getPath() {
    return path;
  }

  public void setPath(String path) {
    this.path = path;
  }

  public CourseContentRepositoryEntryDto type(TypeEnum type) {
    this.type = type;
    return this;
  }

  /**
   * Get type
   * @return type
  */
  @NotNull 
  @Schema(name = "type", required = true)
  public TypeEnum getType() {
    return type;
  }

  public void setType(TypeEnum type) {
    this.type = type;
  }

  public CourseContentRepositoryEntryDto size(Long size) {
    this.size = size;
    return this;
  }

  /**
   * Only for FILE. Size in bytes.
   * @return size
  */
  
  @Schema(name = "size", description = "Only for FILE. Size in bytes.", required = false)
  public Long getSize() {
    return size;
  }

  public void setSize(Long size) {
    this.size = size;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseContentRepositoryEntryDto courseContentRepositoryEntry = (CourseContentRepositoryEntryDto) o;
    return Objects.equals(this.name, courseContentRepositoryEntry.name) &&
        Objects.equals(this.path, courseContentRepositoryEntry.path) &&
        Objects.equals(this.type, courseContentRepositoryEntry.type) &&
        Objects.equals(this.size, courseContentRepositoryEntry.size);
  }

  @Override
  public int hashCode() {
    return Objects.hash(name, path, type, size);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseContentRepositoryEntryDto {\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    path: ").append(toIndentedString(path)).append("\n");
    sb.append("    type: ").append(toIndentedString(type)).append("\n");
    sb.append("    size: ").append(toIndentedString(size)).append("\n");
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

