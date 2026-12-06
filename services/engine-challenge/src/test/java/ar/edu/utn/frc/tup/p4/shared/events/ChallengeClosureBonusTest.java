package ar.edu.utn.frc.tup.p4.shared.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Wire shape and rules of the bonus breakdown inside the closure resources (#607). */
class ChallengeClosureBonusTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void storedWholeCoinsTravelWithTwoDecimals() {
        assertThat(ChallengeClosureBonus.of("DAILY_GOAL", 114, 1).coins()).isEqualTo(new BigDecimal("114.00"));
    }

    @Test
    void zeroCoinsTravelWithTwoDecimals() {
        assertThat(ChallengeClosureBonus.of("DAILY_GOAL", 0, 20).coins()).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void aBonusWithoutCoinsOrXpGrantsNothing() {
        assertThat(ChallengeClosureBonus.of("DAILY_STREAK", 0, 0).grantsNothing()).isTrue();
    }

    @Test
    void aBonusWithOnlyCoinsGrantsSomething() {
        assertThat(ChallengeClosureBonus.of("DAILY_STREAK", 40, 0).grantsNothing()).isFalse();
    }

    @Test
    void aBonusWithOnlyXpGrantsSomething() {
        assertThat(ChallengeClosureBonus.of("CHALLENGE_STREAK", 0, 5).grantsNothing()).isFalse();
    }

    @Test
    void aBonusWithNullCoinsAndNoXpGrantsNothing() {
        assertThat(new ChallengeClosureBonus("DAILY_GOAL", null, 0).grantsNothing()).isTrue();
    }

    @Test
    void aBonusSerializesItsThreeFieldsInOrder() {
        String json = mapper.writeValueAsString(ChallengeClosureBonus.of("DAILY_GOAL", 114, 1));

        assertThat(json).isEqualTo("{\"type\":\"DAILY_GOAL\",\"coins\":114.00,\"xp\":1}");
    }

    @Test
    void theResourcesSendBonusesAfterActiveItem() {
        ChallengeClosureResources resources = new ChallengeClosureResources(new BigDecimal("214.00"), 251,
                false, false, List.of(), List.of(ChallengeClosureBonus.of("DAILY_GOAL", 114, 1)));

        String json = mapper.writeValueAsString(resources);

        assertThat(json).isEqualTo("{\"coins\":214.00,\"xp\":251,\"add_live\":false,\"subtract_live\":false,"
                + "\"active_item\":[],\"bonuses\":[{\"type\":\"DAILY_GOAL\",\"coins\":114.00,\"xp\":1}]}");
    }

    @Test
    void resourcesWithoutBonusesSendAnEmptyList() {
        JsonNode node = mapper.valueToTree(new ChallengeClosureResources(BigDecimal.ZERO, 0, false, false, List.of()));

        assertThat(node.get("bonuses").isArray()).isTrue();
        assertThat(node.get("bonuses")).isEmpty();
    }

    @Test
    void nullBonusesBecomeAnEmptyList() {
        assertThat(new ChallengeClosureResources(BigDecimal.ONE, 1, false, false, List.of(), null).bonuses())
                .isNotNull().isEmpty();
    }

    @Test
    void theBonusListIsACopy() {
        List<ChallengeClosureBonus> source = new ArrayList<>();
        source.add(ChallengeClosureBonus.of("DAILY_GOAL", 1, 1));
        ChallengeClosureResources resources = new ChallengeClosureResources(BigDecimal.ONE, 1, false, false,
                List.of(), source);

        source.clear();

        assertThat(resources.bonuses()).hasSize(1);
    }

    @Test
    void aPayloadWrittenBeforeTheBreakdownStillReads() {
        String oldPayload = "{\"coins\":50.00,\"xp\":100,\"add_live\":false,\"subtract_live\":false,\"active_item\":[]}";

        ChallengeClosureResources resources = mapper.readValue(oldPayload, ChallengeClosureResources.class);

        assertThat(resources.xp()).isEqualTo(100);
        assertThat(resources.bonuses()).isEmpty();
    }

    @Test
    void aPayloadWithTheBreakdownReadsBack() {
        ChallengeClosureResources sent = new ChallengeClosureResources(new BigDecimal("214.00"), 251,
                false, false, List.of(), List.of(ChallengeClosureBonus.of("DAILY_GOAL", 114, 1)));

        ChallengeClosureResources read = mapper.readValue(mapper.writeValueAsString(sent),
                ChallengeClosureResources.class);

        assertThat(read.bonuses()).containsExactly(ChallengeClosureBonus.of("DAILY_GOAL", 114, 1));
    }
}
