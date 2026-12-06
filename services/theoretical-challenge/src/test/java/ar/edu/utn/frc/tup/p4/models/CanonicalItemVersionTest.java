package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Covers {@link CanonicalItemVersion}: the split between student-facing text and the answer key
 * that lets HU48 tell a typo fix (same key) from a regrade (different key).
 */
@DisplayName("CanonicalItemVersion: text vs key separation (CI-67)")
class CanonicalItemVersionTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static CanonicalItemVersion of(final ItemType type, final String payload, final String criterion) {
        return CanonicalItemVersion.of(new ItemVersionView(type, "q", json(payload), json(criterion)));
    }

    private static CanonicalItemVersion mc(final String statement, final String payload, final String criterion) {
        return CanonicalItemVersion.of(new ItemVersionView(ItemType.MULTIPLE_CHOICE, statement,
                json(payload), json(criterion)));
    }

    @Test
    @DisplayName("editing only option and statement text keeps the key unchanged")
    void multipleChoice_textEdit_keepsKey() {
        final CanonicalItemVersion before = mc("Capital of France?",
                "{\"options\":[\"Pariss\",\"Rome\"]}", "{\"correct_index\":0}");
        final CanonicalItemVersion after = mc("What is the capital of France?",
                "{\"options\":[\"Paris\",\"Rome\"]}", "{\"correct_index\":0}");

        assertThat(after.key()).isEqualTo(before.key());
        assertThat(after.texts()).containsEntry("options/a", "Paris");
        assertThat(before.texts()).containsEntry("options/a", "Pariss");
    }

    @Test
    @DisplayName("moving the correct index changes the key")
    void multipleChoice_changingCorrectOption_changesKey() {
        final CanonicalItemVersion before = mc("q", "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}");
        final CanonicalItemVersion after = mc("q", "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":1}");

        assertThat(after.key()).isNotEqualTo(before.key());
    }

    @Test
    @DisplayName("reordering options with stored ids keeps the criterion when the correct id still points to the same option")
    void multipleChoice_reorderWithStoredIds_keepsCriterion() {
        final CanonicalItemVersion before = mc("q",
                "{\"options\":[\"x\",\"y\"],\"option_ids\":[\"i1\",\"i2\"]}", "{\"correct_index\":0}");
        final CanonicalItemVersion after = mc("q",
                "{\"options\":[\"y\",\"x\"],\"option_ids\":[\"i2\",\"i1\"]}", "{\"correct_index\":1}");

        assertThat(after.key().path("criterion").path("correct_id").asString()).isEqualTo("i1");
        assertThat(after.key().path("criterion")).isEqualTo(before.key().path("criterion"));
    }

    @Test
    @DisplayName("correct_indexes and weights become correct_ids and weights_by_id, and roles are annotated")
    void multipleChoice_translatesIndexesAndWeights() {
        final CanonicalItemVersion version = mc("q", "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_indexes\":[1,0],\"weights\":[60,40]}");

        final JsonNode criterion = version.key().path("criterion");
        assertThat(criterion.has("correct_indexes")).isFalse();
        assertThat(criterion.has("weights")).isFalse();
        assertThat(criterion.path("correct_ids")).extracting(JsonNode::asString).containsExactly("a", "b");
        assertThat(criterion.path("weights_by_id").path("a").asInt()).isEqualTo(60);
        assertThat(version.roles().get("options/b").path("correct").asBoolean()).isTrue();
        assertThat(version.roles().get("options/b").path("weight").asInt()).isEqualTo(40);
    }

    @Test
    @DisplayName("an out-of-range correct index is left untouched, so it counts as a key change")
    void multipleChoice_outOfRangeIndex_isKeptAsIs() {
        final CanonicalItemVersion version = mc("q", "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":7}");

        assertThat(version.key().path("criterion").path("correct_index").asInt()).isEqualTo(7);
        assertThat(version.key().path("criterion").has("correct_id")).isFalse();
    }

    @Test
    @DisplayName("unknown criterion fields stay in the key (a field this diff does not know is never a typo)")
    void unknownCriterionField_staysInKey() {
        final CanonicalItemVersion version = mc("q", "{\"options\":[\"a\"]}",
                "{\"correct_index\":0,\"brand_new_rule\":true}");

        assertThat(version.key().path("criterion").path("brand_new_rule").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("matching: pair order does not matter and pairs are translated to ids")
    void matching_pairOrderIsIrrelevant() {
        final String payload = "{\"left\":[\"cat\",\"dog\"],\"right\":[\"meow\",\"woof\"]}";
        final CanonicalItemVersion first = of(ItemType.MATCHING, payload,
                "{\"pairs\":[{\"left\":\"cat\",\"right\":\"meow\"},{\"left\":\"dog\",\"right\":\"woof\"}]}");
        final CanonicalItemVersion second = of(ItemType.MATCHING, payload,
                "{\"pairs\":[{\"left\":\"dog\",\"right\":\"woof\"},{\"left\":\"cat\",\"right\":\"meow\"}]}");

        assertThat(second.key()).isEqualTo(first.key());
        assertThat(first.key().path("criterion").path("pairs").get(0).path("left").asString()).isEqualTo("a");
        assertThat(first.roles().get("left/a").toString()).isEqualTo("[\"a\"]");
    }

    @Test
    @DisplayName("matching: swapping a partner changes the key")
    void matching_changingPartner_changesKey() {
        final String payload = "{\"left\":[\"cat\",\"dog\"],\"right\":[\"meow\",\"woof\"]}";
        final CanonicalItemVersion right = of(ItemType.MATCHING, payload,
                "{\"pairs\":[{\"left\":\"cat\",\"right\":\"meow\"}]}");
        final CanonicalItemVersion wrong = of(ItemType.MATCHING, payload,
                "{\"pairs\":[{\"left\":\"cat\",\"right\":\"woof\"}]}");

        assertThat(wrong.key()).isNotEqualTo(right.key());
    }

    @Test
    @DisplayName("ordering: the correct order is expressed in ids and each item records its position")
    void ordering_translatesOrderToIds() {
        final CanonicalItemVersion version = of(ItemType.ORDERING,
                "{\"items\":[\"second\",\"first\"]}", "{\"order\":[\"first\",\"second\"]}");

        assertThat(version.key().path("criterion").path("order")).extracting(JsonNode::asString)
                .containsExactly("b", "a");
        assertThat(version.roles().get("items/b").asInt()).isZero();
        assertThat(version.roles().get("items/a").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("ordering: an element that is not in the list is kept verbatim")
    void ordering_unknownElement_isKept() {
        final CanonicalItemVersion version = of(ItemType.ORDERING, "{\"items\":[\"a\"]}", "{\"order\":[\"ghost\"]}");

        assertThat(version.key().path("criterion").path("order").get(0).asString()).isEqualTo("ghost");
        assertThat(version.roles().get("items/a").isNull()).isTrue();
    }

    @Test
    @DisplayName("open answer instructions and missing word text are text, not key")
    void textOnlyPayloadFields_moveToTexts() {
        final CanonicalItemVersion open = of(ItemType.OPEN_ANSWER, "{\"instructions\":\"Write 100 words\"}", "{}");
        final CanonicalItemVersion missing = of(ItemType.MISSING_WORD,
                "{\"text\":\"The [[1]] is blue\",\"choices\":[\"sky\"]}", "{}");

        assertThat(open.texts()).containsEntry("payload/instructions", "Write 100 words");
        assertThat(open.key().path("payload").has("instructions")).isFalse();
        assertThat(missing.texts()).containsEntry("payload/text", "The [[1]] is blue");
        assertThat(missing.key().path("payload").path("choices")).hasSize(1);
    }

    @Test
    @DisplayName("null payload and criterion are treated as empty objects and the input is not mutated")
    void nullPayloadAndCriterion_areEmptyObjects() {
        final JsonNode payload = json("{\"options\":[\"a\"],\"option_ids\":[\"z\"]}");
        final CanonicalItemVersion nulls = CanonicalItemVersion.of(
                new ItemVersionView(ItemType.TRUE_FALSE, "q", null, null));
        CanonicalItemVersion.of(new ItemVersionView(ItemType.MULTIPLE_CHOICE, "q", payload, json("{}")));

        assertThat(nulls.key().path("payload").isObject()).isTrue();
        assertThat(nulls.texts()).containsOnlyKeys(CanonicalItemVersion.STATEMENT);
        assertThat(payload.has("option_ids")).isTrue();
    }
}
