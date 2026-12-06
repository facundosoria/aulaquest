package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Current daily goal and streak progress of one student in a course cohort.
 *
 * @param dailyGoal daily goal progress and rewards
 * @param daily consecutive days streak progress and rewards
 * @param challenges consecutive challenges streak progress and rewards
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Progreso de la meta diaria y de las rachas del alumno en un curso")
public record StreakProgressResponse(
        @Schema(description = "Meta diaria")
        @JsonProperty("daily_goal")
        DailyGoal dailyGoal,

        @Schema(description = "Racha de dias")
        Daily daily,

        @Schema(description = "Racha de desafios")
        Challenges challenges) {

    /**
     * Progress and rewards of the daily goal.
     *
     * @param enabled whether the daily goal pays its bonus
     * @param passedToday distinct challenges passed today
     * @param target distinct challenges required to reach the goal
     * @param claimedToday whether the daily goal bonus was already claimed today
     * @param bonusXp configured experience bonus
     * @param bonusCoins configured coin bonus
     */
    @Schema(description = "Progreso y bonos de la meta diaria")
    public record DailyGoal(
            @Schema(description = "Si la meta diaria esta activa")
            boolean enabled,

            @Schema(description = "Desafios aprobados hoy")
            @JsonProperty("passed_today")
            int passedToday,

            @Schema(description = "Objetivo de desafios a aprobar")
            int target,

            @Schema(description = "Si el bono de la meta ya fue cobrado hoy")
            @JsonProperty("claimed_today")
            boolean claimedToday,

            @Schema(description = "Bono de experiencia configurado")
            @JsonProperty("bonus_xp")
            int bonusXp,

            @Schema(description = "Bono de monedas configurado")
            @JsonProperty("bonus_coins")
            int bonusCoins) {
    }

    /**
     * Progress and rewards of the consecutive days streak.
     *
     * @param enabled whether the daily streak is active
     * @param dayRule criterion that makes a day valid
     * @param days consecutive valid days
     * @param minDays days needed before the bonus is paid
     * @param claimedToday whether the daily streak bonus was already claimed today
     * @param boostPercent experience boost percentage earned by the streak
     * @param nextBoostAtDays next streak length that increases the boost
     * @param bonusXp configured experience bonus
     * @param bonusCoins configured coin bonus
     */
    @Schema(description = "Progreso y recompensas de la racha de dias")
    public record Daily(
            @Schema(description = "Si la racha de dias esta activa")
            boolean enabled,

            @Schema(description = "Regla que hace valido un dia")
            @JsonProperty("day_rule")
            String dayRule,

            @Schema(description = "Dias consecutivos validos")
            int days,

            @Schema(description = "Dias minimos para cobrar el bono")
            @JsonProperty("min_days")
            int minDays,

            @Schema(description = "Si el bono de racha de dias ya fue cobrado hoy")
            @JsonProperty("claimed_today")
            boolean claimedToday,

            @Schema(description = "Porcentaje de boost por racha de dias")
            @JsonProperty("boost_percent")
            int boostPercent,

            @Schema(description = "Dias de racha necesarios para el proximo boost")
            @JsonProperty("next_boost_at_days")
            int nextBoostAtDays,

            @Schema(description = "Bono de experiencia configurado")
            @JsonProperty("bonus_xp")
            int bonusXp,

            @Schema(description = "Bono de monedas configurado")
            @JsonProperty("bonus_coins")
            int bonusCoins) {
    }

    /**
     * Progress and rewards of the consecutive challenges streak.
     *
     * @param enabled whether the challenge streak is active
     * @param count consecutive passed challenges
     * @param minChallenges challenges needed before the bonus is paid
     * @param boostPercent experience boost percentage earned by the streak
     * @param nextBoostAtCount next streak length that increases the boost
     * @param bonusXp configured experience bonus
     * @param bonusCoins configured coin bonus
     */
    @Schema(description = "Progreso y recompensas de la racha de desafios")
    public record Challenges(
            @Schema(description = "Si la racha de desafios esta activa")
            boolean enabled,

            @Schema(description = "Desafios consecutivos aprobados")
            int count,

            @Schema(description = "Desafios minimos para cobrar el bono")
            @JsonProperty("min_challenges")
            int minChallenges,

            @Schema(description = "Porcentaje de boost por racha de desafios")
            @JsonProperty("boost_percent")
            int boostPercent,

            @Schema(description = "Desafios de racha necesarios para el proximo boost")
            @JsonProperty("next_boost_at_count")
            int nextBoostAtCount,

            @Schema(description = "Bono de experiencia configurado")
            @JsonProperty("bonus_xp")
            int bonusXp,

            @Schema(description = "Bono de monedas configurado")
            @JsonProperty("bonus_coins")
            int bonusCoins) {
    }
}
