package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings.DayRule;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseStreakSettingsResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** Wire mapping and validation of the Courses streak settings response. */
class CourseStreakSettingsResponseTest {

    private static final String VALID = """
            {"timezone":"America/Argentina/Cordoba",
             "daily_goal":{"enabled":true,"target_challenges":3,"bonus_xp":50,"bonus_coins":100},
             "daily_streak":{"enabled":true,"day_rule":"DAILY_GOAL","min_days":3,"bonus_xp":20,
               "bonus_coins":40,"boost_every_days":10,"boost_step_percent":5,"boost_max_percent":30},
             "challenge_streak":{"enabled":false,"min_challenges":3,"bonus_xp":5,"bonus_coins":10,
               "boost_every_challenges":5,"boost_step_percent":1,"boost_max_percent":20}}
            """;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void mapsSnakeCaseWireNamesToDomainSettings() throws Exception {
        StreakSettings settings = parse(VALID).toSettings();

        assertThat(settings.timezone()).isEqualTo(ZoneId.of("America/Argentina/Cordoba"));
        assertThat(settings.dailyGoal().enabled()).isTrue();
        assertThat(settings.dailyGoal().targetChallenges()).isEqualTo(3);
        assertThat(settings.dailyStreak().dayRule()).isEqualTo(DayRule.DAILY_GOAL);
        assertThat(settings.dailyStreak().boostEveryDays()).isEqualTo(10);
        assertThat(settings.dailyStreak().boostMaxPercent()).isEqualTo(30);
        assertThat(settings.challengeStreak().enabled()).isFalse();
        assertThat(settings.challengeStreak().boostEveryChallenges()).isEqualTo(5);
        assertThat(settings.anyEnabled()).isTrue();
    }

    @Test
    void disabledSettingsMatchTheContractDefaults() {
        StreakSettings disabled = StreakSettings.disabled();

        assertThat(disabled.anyEnabled()).isFalse();
        assertThat(disabled.dailyGoal().targetChallenges()).isEqualTo(3);
        assertThat(disabled.dailyStreak().dayRule()).isEqualTo(DayRule.ANY_PASSED);
        assertThat(disabled.challengeStreak().boostMaxPercent()).isEqualTo(20);
    }

    @Test
    void rejectsInvalidValues() {
        assertInvalid(VALID.replace("\"bonus_xp\":50", "\"bonus_xp\":-1"));
        assertInvalid(VALID.replace("\"bonus_coins\":40", "\"bonus_coins\":-1"));
        assertInvalid(VALID.replace("\"target_challenges\":3", "\"target_challenges\":0"));
        assertInvalid(VALID.replace("\"min_days\":3", "\"min_days\":0"));
        assertInvalid(VALID.replace("\"min_challenges\":3", "\"min_challenges\":0"));
        assertInvalid(VALID.replace("\"boost_every_days\":10", "\"boost_every_days\":0"));
        assertInvalid(VALID.replace("\"boost_every_challenges\":5", "\"boost_every_challenges\":0"));
        assertInvalid(VALID.replace("\"boost_step_percent\":5", "\"boost_step_percent\":-5"));
        assertInvalid(VALID.replace("\"boost_max_percent\":20", "\"boost_max_percent\":-1"));
        assertInvalid(VALID.replace("DAILY_GOAL\"", "WEEKLY\""));
        assertInvalid(VALID.replace("\"day_rule\":\"DAILY_GOAL\",", ""));
        assertInvalid(VALID.replace("America/Argentina/Cordoba", "Mars/Olympus"));
        assertInvalid(VALID.replace("\"timezone\":\"America/Argentina/Cordoba\",", ""));
        assertInvalid(VALID.replace("\"min_days\":3,", ""));
    }

    @Test
    void rejectsMissingBlocks() {
        assertInvalid("{\"timezone\":\"UTC\"}");
    }

    @Test
    void allowsZeroBonusesAndDisabledBoosts() throws Exception {
        StreakSettings settings = parse(VALID.replace("\"bonus_xp\":50", "\"bonus_xp\":0")
                .replace("\"boost_step_percent\":5", "\"boost_step_percent\":0")).toSettings();

        assertThat(settings.dailyGoal().bonusXp()).isZero();
        assertThat(settings.dailyStreak().boostStepPercent()).isZero();
    }

    private CourseStreakSettingsResponse parse(String json) throws Exception {
        return mapper.readValue(json, CourseStreakSettingsResponse.class);
    }

    private void assertInvalid(String json) {
        assertThatThrownBy(() -> parse(json).toSettings()).isInstanceOf(IllegalArgumentException.class);
    }
}
