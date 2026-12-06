package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class AttemptStreaksResponseTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void serializesStreaksBlockMatchingPlatformContractInSnakeCase() throws Exception {
        AttemptStreaksResponse response = new AttemptStreaksResponse(
                new AttemptStreaksResponse.DailyGoal(3, 3, 20, 5),
                new AttemptStreaksResponse.Daily(12, 10, 7, 10, 2),
                new AttemptStreaksResponse.Challenges(6, 1, 1, 5, 1)
        );

        String json = mapper.writeValueAsString(response);

        assertThat(json).contains("\"daily_goal\":{");
        assertThat(json).contains("\"passed_today\":3");
        assertThat(json).contains("\"target\":3");
        assertThat(json).contains("\"bonus_xp\":20");
        assertThat(json).contains("\"bonus_coins\":5");

        assertThat(json).contains("\"daily\":{");
        assertThat(json).contains("\"days\":12");
        assertThat(json).contains("\"boost_percent\":10");
        assertThat(json).contains("\"boost_xp\":7");
        assertThat(json).contains("\"bonus_xp\":10");
        assertThat(json).contains("\"bonus_coins\":2");

        assertThat(json).contains("\"challenges\":{");
        assertThat(json).contains("\"count\":6");
        assertThat(json).contains("\"boost_percent\":1");
        assertThat(json).contains("\"boost_xp\":1");
        assertThat(json).contains("\"bonus_xp\":5");
        assertThat(json).contains("\"bonus_coins\":1");
    }
}
