package ar.edu.utn.frc.tup.p4.shared.api.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StreakProgressResponseTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void serializesTheContractInSnakeCase() throws Exception {
        StreakProgressResponse response = sample();

        JsonNode json = mapper.readTree(mapper.writeValueAsString(response));

        assertThat(fieldNames(json)).containsExactly("daily_goal", "daily", "challenges");
        assertThat(fieldNames(json.get("daily_goal")))
                .containsExactly("enabled", "passed_today", "target", "claimed_today", "bonus_xp", "bonus_coins");
        assertThat(fieldNames(json.get("daily")))
                .containsExactly("enabled", "day_rule", "days", "min_days", "claimed_today",
                        "boost_percent", "next_boost_at_days", "bonus_xp", "bonus_coins");
        assertThat(fieldNames(json.get("challenges")))
                .containsExactly("enabled", "count", "min_challenges", "boost_percent",
                        "next_boost_at_count", "bonus_xp", "bonus_coins");
        assertThat(json.at("/daily_goal/passed_today").asInt()).isEqualTo(2);
        assertThat(json.at("/daily/next_boost_at_days").asInt()).isEqualTo(10);
        assertThat(json.at("/challenges/next_boost_at_count").asInt()).isEqualTo(5);
    }

    @Test
    void roundTripsWithoutLosingValues() throws Exception {
        StreakProgressResponse response = sample();

        String json = mapper.writeValueAsString(response);

        assertThat(mapper.readValue(json, StreakProgressResponse.class)).isEqualTo(response);
    }

    private static StreakProgressResponse sample() {
        return new StreakProgressResponse(
                new StreakProgressResponse.DailyGoal(true, 2, 3, false, 50, 100),
                new StreakProgressResponse.Daily(true, "ANY_PASSED", 7, 3, true, 5, 10, 20, 40),
                new StreakProgressResponse.Challenges(true, 4, 3, 1, 5, 5, 10));
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
