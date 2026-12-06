package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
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
 * Passing target_challenges distinct challenges in a day pays the bonus once that day. The streak of days uses target_challenges with the DAILY_GOAL rule even when the goal is off, so it is always above zero. 
 */

@Schema(name = "StreakDailyGoal", description = "Passing target_challenges distinct challenges in a day pays the bonus once that day. The streak of days uses target_challenges with the DAILY_GOAL rule even when the goal is off, so it is always above zero. ")
@JsonTypeName("StreakDailyGoal")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StreakDailyGoalDto {

  @JsonProperty("enabled")
  private Boolean enabled;

  @JsonProperty("target_challenges")
  private Integer targetChallenges;

  @JsonProperty("bonus_xp")
  private Integer bonusXp;

  @JsonProperty("bonus_coins")
  private Integer bonusCoins;

  public StreakDailyGoalDto enabled(Boolean enabled) {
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

  public StreakDailyGoalDto targetChallenges(Integer targetChallenges) {
    this.targetChallenges = targetChallenges;
    return this;
  }

  /**
   * Get targetChallenges
   * minimum: 1
   * @return targetChallenges
  */
  @NotNull @Min(1) 
  @Schema(name = "target_challenges", example = "3", required = true)
  public Integer getTargetChallenges() {
    return targetChallenges;
  }

  public void setTargetChallenges(Integer targetChallenges) {
    this.targetChallenges = targetChallenges;
  }

  public StreakDailyGoalDto bonusXp(Integer bonusXp) {
    this.bonusXp = bonusXp;
    return this;
  }

  /**
   * Get bonusXp
   * minimum: 0
   * @return bonusXp
  */
  @NotNull @Min(0) 
  @Schema(name = "bonus_xp", example = "50", required = true)
  public Integer getBonusXp() {
    return bonusXp;
  }

  public void setBonusXp(Integer bonusXp) {
    this.bonusXp = bonusXp;
  }

  public StreakDailyGoalDto bonusCoins(Integer bonusCoins) {
    this.bonusCoins = bonusCoins;
    return this;
  }

  /**
   * Get bonusCoins
   * minimum: 0
   * @return bonusCoins
  */
  @NotNull @Min(0) 
  @Schema(name = "bonus_coins", example = "100", required = true)
  public Integer getBonusCoins() {
    return bonusCoins;
  }

  public void setBonusCoins(Integer bonusCoins) {
    this.bonusCoins = bonusCoins;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    StreakDailyGoalDto streakDailyGoal = (StreakDailyGoalDto) o;
    return Objects.equals(this.enabled, streakDailyGoal.enabled) &&
        Objects.equals(this.targetChallenges, streakDailyGoal.targetChallenges) &&
        Objects.equals(this.bonusXp, streakDailyGoal.bonusXp) &&
        Objects.equals(this.bonusCoins, streakDailyGoal.bonusCoins);
  }

  @Override
  public int hashCode() {
    return Objects.hash(enabled, targetChallenges, bonusXp, bonusCoins);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StreakDailyGoalDto {\n");
    sb.append("    enabled: ").append(toIndentedString(enabled)).append("\n");
    sb.append("    targetChallenges: ").append(toIndentedString(targetChallenges)).append("\n");
    sb.append("    bonusXp: ").append(toIndentedString(bonusXp)).append("\n");
    sb.append("    bonusCoins: ").append(toIndentedString(bonusCoins)).append("\n");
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

