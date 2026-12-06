package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Streak and daily goal progress and rewards awarded when the attempt was closed.
 *
 * @param dailyGoal daily goal progress and awarded bonuses
 * @param daily consecutive days streak progress and rewards
 * @param challenges consecutive challenges streak progress and rewards
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Progreso y recompensas de rachas y meta diaria al momento del cierre")
public record AttemptStreaksResponse(
        @Schema(description = "Meta diaria")
        @JsonProperty("daily_goal")
        DailyGoal dailyGoal,

        @Schema(description = "Racha de dias")
        Daily daily,

        @Schema(description = "Racha de desafios")
        Challenges challenges) {

    /**
     * Progress and awarded bonuses for the daily goal.
     *
     * @param passedToday distinct challenges passed on the local day of the attempt
     * @param target required distinct challenges to achieve the goal
     * @param bonusXp experience awarded by the daily goal bonus on this attempt
     * @param bonusCoins coins awarded by the daily goal bonus on this attempt
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Progreso y bonos de la meta diaria")
    public record DailyGoal(
            @Schema(description = "Desafios aprobados en el dia")
            @JsonProperty("passed_today")
            int passedToday,

            @Schema(description = "Objetivo de desafios a aprobar")
            int target,

            @Schema(description = "Bono de experiencia otorgado por la meta")
            @JsonProperty("bonus_xp")
            int bonusXp,

            @Schema(description = "Bono de monedas otorgado por la meta")
            @JsonProperty("bonus_coins")
            int bonusCoins) {
    }

    /**
     * Progress and awarded rewards for the consecutive days streak.
     *
     * @param days consecutive valid days ending on the day the attempt was submitted
     * @param boostPercent experience boost percentage earned by the daily streak
     * @param boostXp experience added by the daily streak boost on this attempt
     * @param bonusXp experience awarded by the daily streak bonus on this attempt
     * @param bonusCoins coins awarded by the daily streak bonus on this attempt
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Progreso y recompensas de la racha de dias")
    public record Daily(
            @Schema(description = "Dias consecutivos validos")
            int days,

            @Schema(description = "Porcentaje de boost por racha de dias")
            @JsonProperty("boost_percent")
            int boostPercent,

            @Schema(description = "Experiencia otorgada por el boost de dias")
            @JsonProperty("boost_xp")
            int boostXp,

            @Schema(description = "Bono de experiencia otorgado por la racha de dias")
            @JsonProperty("bonus_xp")
            int bonusXp,

            @Schema(description = "Bono de monedas otorgado por la racha de dias")
            @JsonProperty("bonus_coins")
            int bonusCoins) {
    }

    /**
     * Progress and awarded rewards for the consecutive challenges streak.
     *
     * @param count consecutive passed challenges ending at this attempt
     * @param boostPercent experience boost percentage earned by the challenge streak
     * @param boostXp experience added by the challenge streak boost on this attempt
     * @param bonusXp experience awarded by the challenge streak bonus on this attempt
     * @param bonusCoins coins awarded by the challenge streak bonus on this attempt
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Progreso y recompensas de la racha de desafios")
    public record Challenges(
            @Schema(description = "Desafios consecutivos aprobados")
            int count,

            @Schema(description = "Porcentaje de boost por racha de desafios")
            @JsonProperty("boost_percent")
            int boostPercent,

            @Schema(description = "Experiencia otorgada por el boost de desafios")
            @JsonProperty("boost_xp")
            int boostXp,

            @Schema(description = "Bono de experiencia otorgado por la racha de desafios")
            @JsonProperty("bonus_xp")
            int bonusXp,

            @Schema(description = "Bono de monedas otorgado por la racha de desafios")
            @JsonProperty("bonus_coins")
            int bonusCoins) {
    }
}
