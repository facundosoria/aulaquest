package com.utn.tpi.roadmap.services.chest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import jakarta.validation.Validation;
import static org.assertj.core.api.Assertions.assertThat;

class ChestMinuteContractTest {
    @ParameterizedTest
    @CsvSource({"1,true", "99999,true", "100000,true", "100001,false",
            "2147483647,false", "0,false", "-1,false"})
    void validatesAccountingRewardBounds(int coins, boolean valid) {
        var request = new ChestConfigRequest(true, coins, 6, 25, null);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request).isEmpty()).isEqualTo(valid);
        }
    }

    @Test
    void rejectsMissingReward() {
        var request = new ChestConfigRequest(true, null, 6, 25, null);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request))
                    .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                            .isEqualTo("rewardCoins"));
        }
    }

    @Test
    void acceptsMinutePrecisionAndCountdownVisibility() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var request = mapper.readValue("{\"enabled\":true,\"reward_coins\":2,\"cooldown_hours\":0,"
                + "\"cooldown_minutes\":30,\"show_countdown\":false}", ChestConfigRequest.class);
        assertThat(mapper.valueToTree(request).get("cooldown_minutes").asInt()).isEqualTo(30);
        assertThat(mapper.valueToTree(request).get("show_countdown").asBoolean()).isFalse();
    }
    @ParameterizedTest
    @CsvSource({"0,0,false", "0,1,true", "1,0,true", "0,59,true", "0,60,false", "0,-1,false"})
    void validatesCombinedCooldownAndMinuteBounds(int hours, int minutes, boolean valid) {
        var request = new ChestConfigRequest(true, 2, hours, 0, null, minutes, 0, true);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request).isEmpty()).isEqualTo(valid);
        }
    }

    @ParameterizedTest
    @CsvSource({"0,0,false", "0,1,true", "1,0,true", "0,59,true", "0,60,false", "0,-1,false"})
    void validatesLimitedAvailability(int hours, int minutes, boolean valid) {
        var request = new ChestConfigRequest(true, 2, 1, 0, hours, 0, minutes, true);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request).isEmpty()).isEqualTo(valid);
        }
    }

    @ParameterizedTest
    @CsvSource({"169,73", "240,120", "2147483647,2147483647"})
    void preservesThePreviouslyAcceptedHourRange(int cooldownHours, int expirationHours) {
        var request = new ChestConfigRequest(true, 2, cooldownHours, 25, expirationHours);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request)).isEmpty();
        }
    }

    @Test
    void acceptsTheLegacyHourOnlyRequestAndUnlimitedAvailability() {
        var request = new ChestConfigRequest(true, 2, 6, 25, null);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request)).isEmpty();
        }
        assertThat(request.cooldownMinutes()).isZero();
        assertThat(request.expirationMinutes()).isZero();
        assertThat(request.showCountdown()).isTrue();
    }
}
