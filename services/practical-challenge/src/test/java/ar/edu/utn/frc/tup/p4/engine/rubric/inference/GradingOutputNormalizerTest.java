package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingOutputNormalizerTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void firstObjectSkipsFencesAndTextAroundTheObject() {
        var node = GradingOutputNormalizer.firstObject("Sure! {not json}\n```json\n{\"a\":{\"b\":\"}\"},\"c\":1}\n```\n{\"x\":2}");

        assertThat(node.get("a").get("b").asText()).isEqualTo("}");
        assertThat(node.get("c").asInt()).isEqualTo(1);
        assertThat(node.has("x")).isFalse();
    }

    @Test
    void firstObjectRejectsDuplicateKeysAndTextWithoutAnObject() {
        assertThatThrownBy(() -> GradingOutputNormalizer.firstObject("{\"a\":1,\"a\":2}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GradingOutputNormalizer.firstObject("```\n{\"a\":{\"b\":1,\"b\":2}}\n```"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GradingOutputNormalizer.firstObject("no object here"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GradingOutputNormalizer.firstObject("{\"a\":")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GradingOutputNormalizer.firstObject(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void scoresAreCoercedToIntegersOnlyWhenTheyAreWholeNumbers() {
        var fixes = new ArrayList<GradingOutputNormalizer.Normalization>();

        assertThat(GradingOutputNormalizer.score(json.readTree("85"), fixes::add)).isEqualTo(85);
        assertThat(fixes).isEmpty();
        assertThat(GradingOutputNormalizer.score(json.readTree("\"85\""), fixes::add)).isEqualTo(85);
        assertThat(GradingOutputNormalizer.score(json.readTree("85.0"), fixes::add)).isEqualTo(85);
        assertThat(GradingOutputNormalizer.score(json.readTree("\" 7.0 \""), fixes::add)).isEqualTo(7);
        assertThat(fixes).hasSize(3);
        assertThat(GradingOutputNormalizer.score(json.readTree("85.5"), fixes::add)).isNull();
        assertThat(GradingOutputNormalizer.score(json.readTree("\"high\""), fixes::add)).isNull();
        assertThat(GradingOutputNormalizer.score(json.readTree("true"), fixes::add)).isNull();
        assertThat(GradingOutputNormalizer.score(json.readTree("null"), fixes::add)).isNull();
        assertThat(GradingOutputNormalizer.score(null, fixes::add)).isNull();
    }

    @Test
    void trimmingNeverSplitsASurrogatePairAndReportsTheFix() {
        var fixes = new ArrayList<GradingOutputNormalizer.Normalization>();
        String text = "ab" + "😀" + "cd";

        assertThat(GradingOutputNormalizer.trim(text, 3, fixes::add)).isEqualTo("ab");
        assertThat(GradingOutputNormalizer.trim("  short  ", 10, fixes::add)).isEqualTo("short");
        assertThat(fixes).containsExactly(GradingOutputNormalizer.Normalization.TEXT_TRIMMED);
    }

    @Test
    void shortListsDropEmptyItemsAndKeepTheFirstTwo() {
        var fixes = new ArrayList<GradingOutputNormalizer.Normalization>();

        var kept = GradingOutputNormalizer.shortList(json.readTree("[\"\", 5, \" One \", \"Two\", \"Three\"]"), fixes::add);

        assertThat(kept).containsExactly("One", "Two");
        assertThat(fixes).containsExactly(GradingOutputNormalizer.Normalization.EMPTY_ITEM_DROPPED,
                GradingOutputNormalizer.Normalization.EMPTY_ITEM_DROPPED,
                GradingOutputNormalizer.Normalization.LIST_TRIMMED);
        assertThat(GradingOutputNormalizer.shortList(json.readTree("\"not a list\""), fixes::add)).isEmpty();
        assertThat(GradingOutputNormalizer.shortList(null, fixes::add)).isEmpty();
    }

    @Test
    void identifiersAreLowercasedAndStripped() {
        var fixes = new ArrayList<GradingOutputNormalizer.Normalization>();

        assertThat(GradingOutputNormalizer.criterionId(" Code_Quality", fixes::add)).isEqualTo("code_quality");
        assertThat(GradingOutputNormalizer.criterionId("code_quality", fixes::add)).isEqualTo("code_quality");
        assertThat(fixes).containsExactly(GradingOutputNormalizer.Normalization.CRITERION_ID_NORMALIZED);
    }
}
