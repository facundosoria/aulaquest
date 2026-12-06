package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExperienceBreakdownResponseTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void publishesTheBreakdownInSnakeCase() throws Exception {
        ExperienceBreakdownResponse response = ExperienceBreakdownResponse.of(new ExperienceBreakdown(169,
                List.of(new ExperienceBreakdown.Row("criterion-correctness", new BigDecimal("132.01"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.AI_ADJUSTMENT,
                        new BigDecimal("38"), null, null, -9))));

        String json = mapper.writeValueAsString(response);

        assertThat(json).contains("\"total_awarded\":169");
        assertThat(json).contains("\"row_id\":\"criterion-correctness\"");
        assertThat(json).contains("\"xp_awarded\":132.01");
        assertThat(json).contains("\"type\":\"AI_ADJUSTMENT\"");
        assertThat(json).contains("\"ai_usage_score\":38");
        assertThat(json).contains("\"bonus_xp\":-9");
    }

    @Test
    void omitsTheFieldsThatDoNotBelongToTheModifierType() throws Exception {
        ExperienceBreakdownResponse response = ExperienceBreakdownResponse.of(new ExperienceBreakdown(201,
                List.of(new ExperienceBreakdown.Row("base", new BigDecimal("178.00"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.CAP, null, null, null, -12))));

        String json = mapper.writeValueAsString(response);

        assertThat(json).contains("\"type\":\"CAP\"");
        assertThat(json).contains("\"bonus_xp\":-12");
        assertThat(json).doesNotContain("ai_usage_score");
        assertThat(json).doesNotContain("multiplier");
        assertThat(json).doesNotContain("effect");
    }

    @Test
    void publishesTheItemBoostWithItsEffectAndFactor() throws Exception {
        ExperienceBreakdownResponse response = ExperienceBreakdownResponse.of(new ExperienceBreakdown(152,
                List.of(new ExperienceBreakdown.Row("base", new BigDecimal("101.00"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.ITEM_XP_BOOST, null,
                        "BOOST_XP", new BigDecimal("1.5"), 51))));

        String json = mapper.writeValueAsString(response);

        assertThat(json).contains("\"effect\":\"BOOST_XP\"");
        assertThat(json).contains("\"multiplier\":1.5");
        assertThat(json).contains("\"bonus_xp\":51");
        assertThat(json).doesNotContain("ai_usage_score");
    }

    @Test
    void publishesFractionalCoinBoostWithoutChangingXp() throws Exception {
        var response = ExperienceBreakdownResponse.of(new ExperienceBreakdown(100, new BigDecimal("137.50"),
                List.of(new ExperienceBreakdown.Row("base", new BigDecimal("100.00"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.ITEM_COINS_BOOST, null,
                        "BOOST_COINS", new BigDecimal("2.75"), 0, null, new BigDecimal("87.50"), null, null, null, null))));
        var json = mapper.readTree(mapper.writeValueAsString(response));
        var modifier = json.get("modifiers").get(0);

        assertThat(json.get("total_coins_awarded").decimalValue()).isEqualByComparingTo("137.50");
        assertThat(modifier.get("type").asText()).isEqualTo("ITEM_COINS_BOOST");
        assertThat(modifier.get("bonus_coins").decimalValue()).isEqualByComparingTo("87.50");
        assertThat(modifier.get("bonus_xp").asInt()).isZero();
        assertThat(modifier.get("multiplier").decimalValue()).isEqualByComparingTo("2.75");
    }

    @Test
    void publishesStreakModifiersAndTotalCoinsAwardedInSnakeCase() throws Exception {
        ExperienceBreakdownResponse response = ExperienceBreakdownResponse.of(new ExperienceBreakdown(341,
                new BigDecimal("120.00"),
                List.of(new ExperienceBreakdown.Row("base", new BigDecimal("249.00"))),
                List.of(
                        new ExperienceBreakdown.Modifier(ExperienceBreakdown.DAILY_STREAK_BOOST,
                                null, null, null, 25, 3, null, 10, null, null, null),
                        new ExperienceBreakdown.Modifier(ExperienceBreakdown.CHALLENGE_STREAK_BOOST,
                                null, null, null, 12, 5, null, 5, null, null, null),
                        new ExperienceBreakdown.Modifier(ExperienceBreakdown.DAILY_GOAL,
                                null, null, null, 10, 1, BigDecimal.valueOf(5), null, null, null, null),
                        new ExperienceBreakdown.Modifier(ExperienceBreakdown.DAILY_STREAK,
                                null, null, null, 30, 3, BigDecimal.valueOf(10), null, null, null, null),
                        new ExperienceBreakdown.Modifier(ExperienceBreakdown.CHALLENGE_STREAK,
                                null, null, null, 15, 5, BigDecimal.valueOf(5), null, null, null, null)
                )));

        String json = mapper.writeValueAsString(response);

        assertThat(json).contains("\"total_awarded\":341");
        assertThat(json).contains("\"total_coins_awarded\":120.00");
        assertThat(json).contains("\"type\":\"DAILY_STREAK_BOOST\"");
        assertThat(json).contains("\"boost_percent\":10");
        assertThat(json).contains("\"streak_length\":3");
        assertThat(json).contains("\"type\":\"DAILY_GOAL\"");
        assertThat(json).contains("\"bonus_coins\":5");
        assertThat(json).contains("\"bonus_xp\":10");
    }
}
