package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseParameterEffectiveValueDto
 */

@JsonTypeName("CourseParameterEffectiveValue")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseParameterEffectiveValueDto {

  @JsonProperty("value")
  private JsonNullable<Object> value = JsonNullable.undefined();

  @JsonProperty("global_version")
  private Integer globalVersion;

  /**
   * Gets or Sets mode
   */
  public enum ModeEnum {
    DEFAULT("DEFAULT"),
    
    OVERRIDDEN("OVERRIDDEN");

    private String value;

    ModeEnum(String value) {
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
    public static ModeEnum fromValue(String value) {
      for (ModeEnum b : ModeEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("mode")
  private ModeEnum mode;

  @JsonProperty("overridden")
  private Boolean overridden;

  @JsonProperty("based_on_global_version")
  private JsonNullable<Integer> basedOnGlobalVersion = JsonNullable.undefined();

  @JsonProperty("updated_by")
  private JsonNullable<UUID> updatedBy = JsonNullable.undefined();

  @JsonProperty("updated_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private JsonNullable<OffsetDateTime> updatedAt = JsonNullable.undefined();

  @JsonProperty("name")
  private JsonNullable<String> name = JsonNullable.undefined();

  @JsonProperty("description")
  private JsonNullable<String> description = JsonNullable.undefined();

  @JsonProperty("value_type")
  private JsonNullable<String> valueType = JsonNullable.undefined();

  @JsonProperty("constraints")
  private JsonNullable<Object> constraints = JsonNullable.undefined();

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("key")
  private String key;

  @JsonProperty("configuration_revision")
  private Long configurationRevision;

  public CourseParameterEffectiveValueDto value(Object value) {
    this.value = JsonNullable.of(value);
    return this;
  }

  /**
   * Get value
   * @return value
  */
  @NotNull 
  @Schema(name = "value", required = true)
  public JsonNullable<Object> getValue() {
    return value;
  }

  public void setValue(JsonNullable<Object> value) {
    this.value = value;
  }

  public CourseParameterEffectiveValueDto globalVersion(Integer globalVersion) {
    this.globalVersion = globalVersion;
    return this;
  }

  /**
   * Get globalVersion
   * @return globalVersion
  */
  @NotNull 
  @Schema(name = "global_version", required = true)
  public Integer getGlobalVersion() {
    return globalVersion;
  }

  public void setGlobalVersion(Integer globalVersion) {
    this.globalVersion = globalVersion;
  }

  public CourseParameterEffectiveValueDto mode(ModeEnum mode) {
    this.mode = mode;
    return this;
  }

  /**
   * Get mode
   * @return mode
  */
  @NotNull 
  @Schema(name = "mode", required = true)
  public ModeEnum getMode() {
    return mode;
  }

  public void setMode(ModeEnum mode) {
    this.mode = mode;
  }

  public CourseParameterEffectiveValueDto overridden(Boolean overridden) {
    this.overridden = overridden;
    return this;
  }

  /**
   * Get overridden
   * @return overridden
  */
  @NotNull 
  @Schema(name = "overridden", required = true)
  public Boolean getOverridden() {
    return overridden;
  }

  public void setOverridden(Boolean overridden) {
    this.overridden = overridden;
  }

  public CourseParameterEffectiveValueDto basedOnGlobalVersion(Integer basedOnGlobalVersion) {
    this.basedOnGlobalVersion = JsonNullable.of(basedOnGlobalVersion);
    return this;
  }

  /**
   * Get basedOnGlobalVersion
   * @return basedOnGlobalVersion
  */
  
  @Schema(name = "based_on_global_version", required = false)
  public JsonNullable<Integer> getBasedOnGlobalVersion() {
    return basedOnGlobalVersion;
  }

  public void setBasedOnGlobalVersion(JsonNullable<Integer> basedOnGlobalVersion) {
    this.basedOnGlobalVersion = basedOnGlobalVersion;
  }

  public CourseParameterEffectiveValueDto updatedBy(UUID updatedBy) {
    this.updatedBy = JsonNullable.of(updatedBy);
    return this;
  }

  /**
   * Get updatedBy
   * @return updatedBy
  */
  @Valid 
  @Schema(name = "updated_by", required = false)
  public JsonNullable<UUID> getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(JsonNullable<UUID> updatedBy) {
    this.updatedBy = updatedBy;
  }

  public CourseParameterEffectiveValueDto updatedAt(OffsetDateTime updatedAt) {
    this.updatedAt = JsonNullable.of(updatedAt);
    return this;
  }

  /**
   * Get updatedAt
   * @return updatedAt
  */
  @Valid 
  @Schema(name = "updated_at", required = false)
  public JsonNullable<OffsetDateTime> getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(JsonNullable<OffsetDateTime> updatedAt) {
    this.updatedAt = updatedAt;
  }

  public CourseParameterEffectiveValueDto name(String name) {
    this.name = JsonNullable.of(name);
    return this;
  }

  /**
   * Get name
   * @return name
  */
  
  @Schema(name = "name", required = false)
  public JsonNullable<String> getName() {
    return name;
  }

  public void setName(JsonNullable<String> name) {
    this.name = name;
  }

  public CourseParameterEffectiveValueDto description(String description) {
    this.description = JsonNullable.of(description);
    return this;
  }

  /**
   * Get description
   * @return description
  */
  
  @Schema(name = "description", required = false)
  public JsonNullable<String> getDescription() {
    return description;
  }

  public void setDescription(JsonNullable<String> description) {
    this.description = description;
  }

  public CourseParameterEffectiveValueDto valueType(String valueType) {
    this.valueType = JsonNullable.of(valueType);
    return this;
  }

  /**
   * Get valueType
   * @return valueType
  */
  
  @Schema(name = "value_type", required = false)
  public JsonNullable<String> getValueType() {
    return valueType;
  }

  public void setValueType(JsonNullable<String> valueType) {
    this.valueType = valueType;
  }

  public CourseParameterEffectiveValueDto constraints(Object constraints) {
    this.constraints = JsonNullable.of(constraints);
    return this;
  }

  /**
   * Get constraints
   * @return constraints
  */
  
  @Schema(name = "constraints", required = false)
  public JsonNullable<Object> getConstraints() {
    return constraints;
  }

  public void setConstraints(JsonNullable<Object> constraints) {
    this.constraints = constraints;
  }

  public CourseParameterEffectiveValueDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @NotNull @Valid 
  @Schema(name = "course_cohort_id", required = true)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public CourseParameterEffectiveValueDto key(String key) {
    this.key = key;
    return this;
  }

  /**
   * Get key
   * @return key
  */
  @NotNull 
  @Schema(name = "key", required = true)
  public String getKey() {
    return key;
  }

  public void setKey(String key) {
    this.key = key;
  }

  public CourseParameterEffectiveValueDto configurationRevision(Long configurationRevision) {
    this.configurationRevision = configurationRevision;
    return this;
  }

  /**
   * Get configurationRevision
   * @return configurationRevision
  */
  @NotNull 
  @Schema(name = "configuration_revision", required = true)
  public Long getConfigurationRevision() {
    return configurationRevision;
  }

  public void setConfigurationRevision(Long configurationRevision) {
    this.configurationRevision = configurationRevision;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseParameterEffectiveValueDto courseParameterEffectiveValue = (CourseParameterEffectiveValueDto) o;
    return Objects.equals(this.value, courseParameterEffectiveValue.value) &&
        Objects.equals(this.globalVersion, courseParameterEffectiveValue.globalVersion) &&
        Objects.equals(this.mode, courseParameterEffectiveValue.mode) &&
        Objects.equals(this.overridden, courseParameterEffectiveValue.overridden) &&
        Objects.equals(this.basedOnGlobalVersion, courseParameterEffectiveValue.basedOnGlobalVersion) &&
        Objects.equals(this.updatedBy, courseParameterEffectiveValue.updatedBy) &&
        Objects.equals(this.updatedAt, courseParameterEffectiveValue.updatedAt) &&
        Objects.equals(this.name, courseParameterEffectiveValue.name) &&
        Objects.equals(this.description, courseParameterEffectiveValue.description) &&
        Objects.equals(this.valueType, courseParameterEffectiveValue.valueType) &&
        Objects.equals(this.constraints, courseParameterEffectiveValue.constraints) &&
        Objects.equals(this.courseCohortId, courseParameterEffectiveValue.courseCohortId) &&
        Objects.equals(this.key, courseParameterEffectiveValue.key) &&
        Objects.equals(this.configurationRevision, courseParameterEffectiveValue.configurationRevision);
  }

  private static <T> boolean equalsNullable(JsonNullable<T> a, JsonNullable<T> b) {
    return a == b || (a != null && b != null && a.isPresent() && b.isPresent() && Objects.deepEquals(a.get(), b.get()));
  }

  @Override
  public int hashCode() {
    return Objects.hash(value, globalVersion, mode, overridden, basedOnGlobalVersion, updatedBy, updatedAt, name, description, valueType, constraints, courseCohortId, key, configurationRevision);
  }

  private static <T> int hashCodeNullable(JsonNullable<T> a) {
    if (a == null) {
      return 1;
    }
    return a.isPresent() ? Arrays.deepHashCode(new Object[]{a.get()}) : 31;
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseParameterEffectiveValueDto {\n");
    sb.append("    value: ").append(toIndentedString(value)).append("\n");
    sb.append("    globalVersion: ").append(toIndentedString(globalVersion)).append("\n");
    sb.append("    mode: ").append(toIndentedString(mode)).append("\n");
    sb.append("    overridden: ").append(toIndentedString(overridden)).append("\n");
    sb.append("    basedOnGlobalVersion: ").append(toIndentedString(basedOnGlobalVersion)).append("\n");
    sb.append("    updatedBy: ").append(toIndentedString(updatedBy)).append("\n");
    sb.append("    updatedAt: ").append(toIndentedString(updatedAt)).append("\n");
    sb.append("    name: ").append(toIndentedString(name)).append("\n");
    sb.append("    description: ").append(toIndentedString(description)).append("\n");
    sb.append("    valueType: ").append(toIndentedString(valueType)).append("\n");
    sb.append("    constraints: ").append(toIndentedString(constraints)).append("\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    key: ").append(toIndentedString(key)).append("\n");
    sb.append("    configurationRevision: ").append(toIndentedString(configurationRevision)).append("\n");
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

