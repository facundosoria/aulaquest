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
 * Streak of passed attempts of distinct challenges in a row; a failed one resets it. From min_challenges on it pays the bonus on every passed attempt; its XP boost is min(boost_max_percent, floor(challenges / boost_every_challenges) * boost_step_percent). 
 */

@Schema(name = "StreakChallengeStreak", description = "Streak of passed attempts of distinct challenges in a row; a failed one resets it. From min_challenges on it pays the bonus on every passed attempt; its XP boost is min(boost_max_percent, floor(challenges / boost_every_challenges) * boost_step_percent). ")
@JsonTypeName("StreakChallengeStreak")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class StreakChallengeStreakDto {

  @JsonProperty("enabled")
  private Boolean enabled;

  @JsonProperty("min_challenges")
  private Integer minChallenges;

  @JsonProperty("bonus_xp")
  private Integer bonusXp;

  @JsonProperty("bonus_coins")
  private Integer bonusCoins;

  @JsonProperty("boost_every_challenges")
  private Integer boostEveryChallenges;

  @JsonProperty("boost_step_percent")
  private Integer boostStepPercent;

  @JsonProperty("boost_max_percent")
  private Integer boostMaxPercent;

  public StreakChallengeStreakDto enabled(Boolean enabled) {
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

  public StreakChallengeStreakDto minChallenges(Integer minChallenges) {
    this.minChallenges = minChallenges;
    return this;
  }

  /**
   * Get minChallenges
   * minimum: 1
   * @return minChallenges
  */
  @NotNull @Min(1) 
  @Schema(name = "min_challenges", example = "3", required = true)
  public Integer getMinChallenges() {
    return minChallenges;
  }

  public void setMinChallenges(Integer minChallenges) {
    this.minChallenges = minChallenges;
  }

  public StreakChallengeStreakDto bonusXp(Integer bonusXp) {
    this.bonusXp = bonusXp;
    return this;
  }

  /**
   * Get bonusXp
   * minimum: 0
   * @return bonusXp
  */
  @NotNull @Min(0) 
  @Schema(name = "bonus_xp", example = "5", required = true)
  public Integer getBonusXp() {
    return bonusXp;
  }

  public void setBonusXp(Integer bonusXp) {
    this.bonusXp = bonusXp;
  }

  public StreakChallengeStreakDto bonusCoins(Integer bonusCoins) {
    this.bonusCoins = bonusCoins;
    return this;
  }

  /**
   * Get bonusCoins
   * minimum: 0
   * @return bonusCoins
  */
  @NotNull @Min(0) 
  @Schema(name = "bonus_coins", example = "10", required = true)
  public Integer getBonusCoins() {
    return bonusCoins;
  }

  public void setBonusCoins(Integer bonusCoins) {
    this.bonusCoins = bonusCoins;
  }

  public StreakChallengeStreakDto boostEveryChallenges(Integer boostEveryChallenges) {
    this.boostEveryChallenges = boostEveryChallenges;
    return this;
  }

  /**
   * Get boostEveryChallenges
   * minimum: 1
   * @return boostEveryChallenges
  */
  @NotNull @Min(1) 
  @Schema(name = "boost_every_challenges", example = "5", required = true)
  public Integer getBoostEveryChallenges() {
    return boostEveryChallenges;
  }

  public void setBoostEveryChallenges(Integer boostEveryChallenges) {
    this.boostEveryChallenges = boostEveryChallenges;
  }

  public StreakChallengeStreakDto boostStepPercent(Integer boostStepPercent) {
    this.boostStepPercent = boostStepPercent;
    return this;
  }

  /**
   * Get boostStepPercent
   * minimum: 0
   * @return boostStepPercent
  */
  @NotNull @Min(0) 
  @Schema(name = "boost_step_percent", example = "1", required = true)
  public Integer getBoostStepPercent() {
    return boostStepPercent;
  }

  public void setBoostStepPercent(Integer boostStepPercent) {
    this.boostStepPercent = boostStepPercent;
  }

  public StreakChallengeStreakDto boostMaxPercent(Integer boostMaxPercent) {
    this.boostMaxPercent = boostMaxPercent;
    return this;
  }

  /**
   * Get boostMaxPercent
   * minimum: 0
   * @return boostMaxPercent
  */
  @NotNull @Min(0) 
  @Schema(name = "boost_max_percent", example = "20", required = true)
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
    StreakChallengeStreakDto streakChallengeStreak = (StreakChallengeStreakDto) o;
    return Objects.equals(this.enabled, streakChallengeStreak.enabled) &&
        Objects.equals(this.minChallenges, streakChallengeStreak.minChallenges) &&
        Objects.equals(this.bonusXp, streakChallengeStreak.bonusXp) &&
        Objects.equals(this.bonusCoins, streakChallengeStreak.bonusCoins) &&
        Objects.equals(this.boostEveryChallenges, streakChallengeStreak.boostEveryChallenges) &&
        Objects.equals(this.boostStepPercent, streakChallengeStreak.boostStepPercent) &&
        Objects.equals(this.boostMaxPercent, streakChallengeStreak.boostMaxPercent);
  }

  @Override
  public int hashCode() {
    return Objects.hash(enabled, minChallenges, bonusXp, bonusCoins, boostEveryChallenges, boostStepPercent, boostMaxPercent);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class StreakChallengeStreakDto {\n");
    sb.append("    enabled: ").append(toIndentedString(enabled)).append("\n");
    sb.append("    minChallenges: ").append(toIndentedString(minChallenges)).append("\n");
    sb.append("    bonusXp: ").append(toIndentedString(bonusXp)).append("\n");
    sb.append("    bonusCoins: ").append(toIndentedString(bonusCoins)).append("\n");
    sb.append("    boostEveryChallenges: ").append(toIndentedString(boostEveryChallenges)).append("\n");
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

