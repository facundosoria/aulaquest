package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionConditionDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionOnUnmetDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionOperatorDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * Flat Moodle-style section restriction set. An empty list adds no restriction for either ALL or ANY. Multiple GROUP conditions are evaluated as a single combined block with OR semantics.
 */

@Schema(name = "SectionRestrictionConfiguration", description = "Flat Moodle-style section restriction set. An empty list adds no restriction for either ALL or ANY. Multiple GROUP conditions are evaluated as a single combined block with OR semantics.")
@JsonTypeName("SectionRestrictionConfiguration")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SectionRestrictionConfigurationDto {

  @JsonProperty("operator")
  private RestrictionOperatorDto operator;

  @JsonProperty("on_unmet")
  private RestrictionOnUnmetDto onUnmet;

  @JsonProperty("conditions")
  @Valid
  private List<RestrictionConditionDto> conditions = new ArrayList<>();

  public SectionRestrictionConfigurationDto operator(RestrictionOperatorDto operator) {
    this.operator = operator;
    return this;
  }

  /**
   * Get operator
   * @return operator
  */
  @NotNull @Valid 
  @Schema(name = "operator", required = true)
  public RestrictionOperatorDto getOperator() {
    return operator;
  }

  public void setOperator(RestrictionOperatorDto operator) {
    this.operator = operator;
  }

  public SectionRestrictionConfigurationDto onUnmet(RestrictionOnUnmetDto onUnmet) {
    this.onUnmet = onUnmet;
    return this;
  }

  /**
   * Get onUnmet
   * @return onUnmet
  */
  @NotNull @Valid 
  @Schema(name = "on_unmet", required = true)
  public RestrictionOnUnmetDto getOnUnmet() {
    return onUnmet;
  }

  public void setOnUnmet(RestrictionOnUnmetDto onUnmet) {
    this.onUnmet = onUnmet;
  }

  public SectionRestrictionConfigurationDto conditions(List<RestrictionConditionDto> conditions) {
    this.conditions = conditions;
    return this;
  }

  public SectionRestrictionConfigurationDto addConditionsItem(RestrictionConditionDto conditionsItem) {
    this.conditions.add(conditionsItem);
    return this;
  }

  /**
   * Get conditions
   * @return conditions
  */
  @NotNull @Valid @Size(max = 10) 
  @Schema(name = "conditions", required = true)
  public List<RestrictionConditionDto> getConditions() {
    return conditions;
  }

  public void setConditions(List<RestrictionConditionDto> conditions) {
    this.conditions = conditions;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SectionRestrictionConfigurationDto sectionRestrictionConfiguration = (SectionRestrictionConfigurationDto) o;
    return Objects.equals(this.operator, sectionRestrictionConfiguration.operator) &&
        Objects.equals(this.onUnmet, sectionRestrictionConfiguration.onUnmet) &&
        Objects.equals(this.conditions, sectionRestrictionConfiguration.conditions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(operator, onUnmet, conditions);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SectionRestrictionConfigurationDto {\n");
    sb.append("    operator: ").append(toIndentedString(operator)).append("\n");
    sb.append("    onUnmet: ").append(toIndentedString(onUnmet)).append("\n");
    sb.append("    conditions: ").append(toIndentedString(conditions)).append("\n");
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

