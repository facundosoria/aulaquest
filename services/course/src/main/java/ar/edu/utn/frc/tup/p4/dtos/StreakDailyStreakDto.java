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
 * Streak of valid days in a row. From min_days on it pays the bonus once a day; its XP boost is min(boost_max_percent, floor(days / boost_every_days) * boost_step_percent). 
 */

@Schema(name = "StreakDailyStreak", description = "Streak of valid days in a row. From min_days on it pays the bonus once a day; its XP boost is min(boost_max_percent, floor(days / boost_every_days) * boost_step_percent). ")
@JsonTypeName("StreakDailyStreak")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StreakDailyStreakDto {

  @JsonProperty("enabled")
  private Boolean enabled;

  /**
   * ANY_PASSED: the day counts with one passed challenge. DAILY_GOAL: the day counts when the daily goal was reached. 
   */
  public enum DayRuleEnum {
    ANY_PASSED("ANY_PASSED"),
    
    DAILY_GOAL("DAILY_GOAL");

    private String value;

    DayRuleEnum(String value) {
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
    public static DayRuleEnum fromValue(String value) {
      for (DayRuleEnum b : DayRuleEnum.values()) {
        if (b.value.equals(value)) {
          return b;
        }
      }
      throw new IllegalArgumentException("Unexpected value '" + value + "'");
    }
  }

  @JsonProperty("day_rule")
  private DayRuleEnum dayRule;

  @JsonProperty("min_days")
  private Integer minDays;

  @JsonProperty("bonus_xp")
  private Integer bonusXp;

  @JsonProperty("bonus_coins")
  private Integer bonusCoins;

  @JsonProperty("boost_every_days")
  private Integer boostEveryDays;

  @JsonProperty("boost_step_percent")
  private Integer boostStepPercent;

  @JsonProperty("boost_max_percent")
  private Integer boostMaxPercent;

  public StreakDailyStreakDto enabled(Boolean enabled) {
    this.enabled = enabled;
    return this;
  }

  /**
   * Get enabled
   * @return enabled
  */
  @NotNull 
  @Schema(name = "enabled", example = "false", required = true)
  public Boolean getEnabled() {
    return enabled;
  }

  public void setEnabled(Boolean enabled) {
    this.enabled = enabled;
  }

  public StreakDailyStreakDto dayRule(DayRuleEnum dayRule) {
    this.dayRule = dayRule;
    return this;
  }

  /**
   * ANY_PASSED: the day counts with one passed challenge. DAILY_GOAL: the day counts when the daily goal was reached. 
   * @return dayRule
  */
  @NotNull 
  @Schema(name = "day_rule", example = "ANY_PASSED", description = "ANY_PASSED: the day counts with one passed challenge. DAILY_GOAL: the day counts when the daily goal was reached. ", required = true)
  public DayRuleEnum getDayRule() {
    return dayRule;
  }

  public void setDayRule(DayRuleEnum dayRule) {
    this.dayRule = dayRule;
  }

  public StreakDailyStreakDto minDays(Integer minDays) {
    this.minDays = minDays;
    return this;
  }

  /**
   * Get minDays
   * minimum: 1
   * @return minDays
  */
  @NotNull @Min(1) 
  @Schema(name = "min_days", example = "3", required = true)
  public Integer getMinDays() {
    return minDays;
  }

  public void setMinDays(Integer minDays) {
    this.minDays = minDays;
  }

  public StreakDailyStreakDto bonusXp(Integer bonusXp) {
    this.bonusXp = bonusXp;
    return this;
  }

  /**
   * Get bonusXp
   * minimum: 0
   * @return bonusXp
  */
  @NotNull @Min(0) 
  @Schema(name = "bonus_xp", example = "20", required = true)
  public Integer getBonusXp() {
    return bonusXp;
  }

  public void setBonusXp(Integer bonusXp) {
    this.bonusXp = bonusXp;
  }

  public StreakDailyStreakDto bonusCoins(Integer bonusCoins) {
    this.bonusCoins = bonusCoins;
    return this;
  }

  /**
   * Get bonusCoins
   * minimum: 0
   * @return bonusCoins
  */
  @NotNull @Min(0) 
  @Schema(name = "bonus_coins", example = "40", required = true)
  public Integer getBonusCoins() {
    return bonusCoins;
  }

  public void setBonusCoins(Integer bonusCoins) {
    this.bonusCoins = bonusCoins;
  }

  public StreakDailyStreakDto boostEveryDays(Integer boostEveryDays) {
    this.boostEveryDays = boostEveryDays;
    return this;
  }

  /**
   * Get boostEveryDays
   * minimum: 1
   * @return boostEveryDays
  */
  @NotNull @Min(1) 
  @Schema(name = "boost_every_days", example = "10", required = true)
  public Integer getBoostEveryDays() {
    return boostEveryDays;
  }

  public void setBoostEveryDays(Integer boostEveryDays) {
    this.boostEveryDays = boostEveryDays;
  }

  public StreakDailyStreakDto boostStepPercent(Integer boostStepPercent) {
    this.boostStepPercent = boostStepPercent;
    return this;
  }

  /**
   * Get boostStepPercent
   * minimum: 0
   * @return boostStepPercent
  */
  @NotNull @Min(0) 
  @Schema(name = "boost_step_percent", example = "5", required = true)
  public Integer getBoostStepPercent() {
    return boostStepPercent;
  }

  public void setBoostStepPercent(Integer boostStepPercent) {
    this.boostStepPercent = boostStepPercent;
  }

  public StreakDailyStreakDto boostMaxPercent(Integer boostMaxPercent) {
    this.boostMaxPercent = boostMaxPercent;
    return this;
  }

  /**
   * Get boostMaxPercent
   * minimum: 0
   * @return boostMaxPercent
  */
  @NotNull @Min(0) 
  @Schema(name = "boost_max_percent", example = "30", required = true)
  public Integer getBoostMaxPercent() {
    return boostMaxPercent;
  }

  public void setBoostMaxPercent(Integer boostMaxPercent) {
    this.boostMaxPercent = boostMaxPercent;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    StreakDailyStreakDto streakDailyStreak = (StreakDailyStreakDto) o;
    return Objects.equals(this.enabled, streakDailyStreak.enabled) &&
        Objects.equals(this.dayRule, streakDailyStreak.dayRule) &&
        Objects.equals(this.minDays, streakDailyStreak.minDays) &&
        Objects.equals(this.bonusXp, streakDailyStreak.bonusXp) &&
        Objects.equals(this.bonusCoins, streakDailyStreak.bonusCoins) &&
        Objects.equals(this.boostEveryDays, streakDailyStreak.boostEveryDays) &&
        Objects.equals(this.boostStepPercent, streakDailyStreak.boostStepPercent) &&
        Objects.equals(this.boostMaxPercent, streakDailyStreak.boostMaxPercent);
  }

  @Override
  public int hashCode() {
    return Objects.hash(enabled, dayRule, minDays, bonusXp, bonusCoins, boostEveryDays, boostStepPercent, boostMaxPercent);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StreakDailyStreakDto {\n");
    sb.append("    enabled: ").append(toIndentedString(enabled)).append("\n");
    sb.append("    dayRule: ").append(toIndentedString(dayRule)).append("\n");
    sb.append("    minDays: ").append(toIndentedString(minDays)).append("\n");
    sb.append("    bonusXp: ").append(toIndentedString(bonusXp)).append("\n");
    sb.append("    bonusCoins: ").append(toIndentedString(bonusCoins)).append("\n");
    sb.append("    boostEveryDays: ").append(toIndentedString(boostEveryDays)).append("\n");
    sb.append("    boostStepPercent: ").append(toIndentedString(boostStepPercent)).append("\n");
    sb.append("    boostMaxPercent: ").append(toIndentedString(boostMaxPercent)).append("\n");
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

