package ar.edu.utn.frc.tup.p4.validation.impl;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class TextArraysAuditTest {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(strings = {"1", "true", "null", "{}", "[]"})
    void TIP03_rejectsNonStringsBeforePresentation(final String value) {
        var options = MAPPER.readTree("{\"options\":[\"a\"," + value + "]}");
        assertThat(new MultipleChoicePayloadValidator().validate(options,
                MAPPER.readTree("{\"correct_index\":0}"))).isNotEmpty();
        assertThat(new ShortAnswerPayloadValidator().validate(MAPPER.createObjectNode(),
                MAPPER.readTree("{\"answers\":[" + value + "]}"))).isNotEmpty();
        var ordering = MAPPER.readTree("{\"items\":[\"a\",\"1\"]}");
        assertThat(new OrderingPayloadValidator().validate(ordering,
                MAPPER.readTree("{\"order\":[\"a\"," + value + "]}"))).isNotEmpty();
        assertThat(new OrderingPayloadValidator().validate(MAPPER.readTree("{\"items\":[\"a\"," + value + "]}"),
                MAPPER.readTree("{\"order\":[\"a\",\"1\"]}"))).isNotEmpty();
        assertThat(new MatchingPayloadValidator().validate(
                MAPPER.readTree("{\"left\":[" + value + "],\"right\":[\"1\"]}"),
                MAPPER.readTree("{\"pairs\":[{\"left\":\"1\",\"right\":\"1\"}]}"))).isNotEmpty();
        assertThat(new MatchingPayloadValidator().validate(
                MAPPER.readTree("{\"left\":[\"1\"],\"right\":[" + value + "]}"),
                MAPPER.readTree("{\"pairs\":[{\"left\":\"1\",\"right\":\"1\"}]}"))).isNotEmpty();
        assertThat(new MissingWordPayloadValidator().validate(
                MAPPER.readTree("{\"text\":\"___\",\"gaps\":[{\"options\":[\"a\"," + value + "]}]}"),
                MAPPER.readTree("{\"gaps\":[{\"correct_index\":0}]}"))).isNotEmpty();
        assertThat(new DragAndDropMarkersPayloadValidator().validate(
                MAPPER.readTree("{\"markers\":[" + value + "],\"zones\":[{\"id\":\"z\",\"shape\":\"point\",\"x\":1,\"y\":1}]}"),
                MAPPER.readTree("{\"matches\":[{\"marker_index\":0,\"zone_id\":\"z\",\"shape\":\"point\",\"x\":1,\"y\":1,\"tolerance\":0}]}")))
                .isNotEmpty();
    }
}
