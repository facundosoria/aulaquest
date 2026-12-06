package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.StreakChallengeStreakDto;
import ar.edu.utn.frc.tup.p4.dtos.StreakDailyGoalDto;
import ar.edu.utn.frc.tup.p4.dtos.StreakDailyStreakDto;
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
 * Streak settings of a cohort. Courses keeps them and hands them over; the challenge engine computes the streaks, using the submission date in timezone. Every field is required on PUT. 
 */

@Schema(name = "CourseCohortStreakSettings", description = "Streak settings of a cohort. Courses keeps them and hands them over; the challenge engine computes the streaks, using the submission date in timezone. Every field is required on PUT. ")
@JsonTypeName("CourseCohortStreakSettings")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseCohortStreakSettingsDto {

  @JsonProperty("timezone")
  private String timezone;

  @JsonProperty("daily_goal")
  private StreakDailyGoalDto dailyGoal;

  @JsonProperty("daily_streak")
  private StreakDailyStreakDto dailyStreak;

  @JsonProperty("challenge_streak")
  private StreakChallengeStreakDto challengeStreak;

  public CourseCohortStreakSettingsDto timezone(String timezone) {
    this.timezone = timezone;
    return this;
  }

  /**
   * IANA zone that decides the day of a submission
   * @return timezone
  */
  @NotNull @Size(max = 64) 
  @Schema(name = "timezone", example = "America/Argentina/Cordoba", description = "IANA zone that decides the day of a submission", required = true)
  public String getTimezone() {
    return timezone;
  }

  public void setTimezone(String timezone) {
    this.timezone = timezone;
  }

  public CourseCohortStreakSettingsDto dailyGoal(StreakDailyGoalDto dailyGoal) {
    this.dailyGoal = dailyGoal;
    return this;
  }

  /**
   * Get dailyGoal
   * @return dailyGoal
  */
  @NotNull @Valid 
  @Schema(name = "daily_goal", required = true)
  public StreakDailyGoalDto getDailyGoal() {
    return dailyGoal;
  }

  public void setDailyGoal(StreakDailyGoalDto dailyGoal) {
    this.dailyGoal = dailyGoal;
  }

  public CourseCohortStreakSettingsDto dailyStreak(StreakDailyStreakDto dailyStreak) {
    this.dailyStreak = dailyStreak;
    return this;
  }

  /**
   * Get dailyStreak
   * @return dailyStreak
  */
  @NotNull @Valid 
  @Schema(name = "daily_streak", required = true)
  public StreakDailyStreakDto getDailyStreak() {
    return dailyStreak;
  }

  public void setDailyStreak(StreakDailyStreakDto dailyStreak) {
    this.dailyStreak = dailyStreak;
  }

  public CourseCohortStreakSettingsDto challengeStreak(StreakChallengeStreakDto challengeStreak) {
    this.challengeStreak = challengeStreak;
    return this;
  }

  /**
   * Get challengeStreak
   * @return challengeStreak
  */
  @NotNull @Valid 
  @Schema(name = "challenge_streak", required = true)
  public StreakChallengeStreakDto getChallengeStreak() {
    return challengeStreak;
  }

  public void setChallengeStreak(StreakChallengeStreakDto challengeStreak) {
    this.challengeStreak = challengeStreak;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseCohortStreakSettingsDto courseCohortStreakSettings = (CourseCohortStreakSettingsDto) o;
    return Objects.equals(this.timezone, courseCohortStreakSettings.timezone) &&
        Objects.equals(this.dailyGoal, courseCohortStreakSettings.dailyGoal) &&
        Objects.equals(this.dailyStreak, courseCohortStreakSettings.dailyStreak) &&
        Objects.equals(this.challengeStreak, courseCohortStreakSettings.challengeStreak);
  }

  @Override
  public int hashCode() {
    return Objects.hash(timezone, dailyGoal, dailyStreak, challengeStreak);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseCohortStreakSettingsDto {\n");
    sb.append("    timezone: ").append(toIndentedString(timezone)).append("\n");
    sb.append("    dailyGoal: ").append(toIndentedString(dailyGoal)).append("\n");
    sb.append("    dailyStreak: ").append(toIndentedString(dailyStreak)).append("\n");
    sb.append("    challengeStreak: ").append(toIndentedString(challengeStreak)).append("\n");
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

