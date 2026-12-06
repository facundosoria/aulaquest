package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Covers {@link OptionList}: which item types carry option identities, how implicit ids are
 * derived from the position, and how stored ids are used only when they line up with the list.
 */
@DisplayName("OptionList: option identity of a payload list")
class OptionListTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static OptionList options() {
        return OptionList.of(ItemType.MULTIPLE_CHOICE).get(0);
    }

    @ParameterizedTest
    @CsvSource({"0,a", "1,b", "25,z", "26,aa", "27,ab", "51,az", "52,ba", "701,zz", "702,aaa"})
    @DisplayName("implicitId follows the spreadsheet column sequence (a..z, aa, ab...)")
    void implicitId_followsColumnSequence(final int index, final String expected) {
        assertThat(OptionList.implicitId(index)).isEqualTo(expected);
    }

    @Test
    @DisplayName("of returns the identity lists per type and an empty list for the rest")
    void of_perType() {
        assertThat(OptionList.of(ItemType.MULTIPLE_CHOICE)).extracting(OptionList::field).containsExactly("options");
        assertThat(OptionList.of(ItemType.MATCHING)).extracting(OptionList::field).containsExactly("left", "right");
        assertThat(OptionList.of(ItemType.ORDERING)).extracting(OptionList::idsField).containsExactly("item_ids");
        assertThat(OptionList.of(ItemType.TRUE_FALSE)).isEmpty();
        assertThat(OptionList.of(null)).isEmpty();
    }

    @Test
    @DisplayName("allIdsFields lists every ids array once, in snake_case")
    void allIdsFields_listsEveryArrayOnce() {
        assertThat(OptionList.allIdsFields())
                .containsExactlyInAnyOrder("option_ids", "left_ids", "right_ids", "item_ids");
    }

    @Test
    @DisplayName("null payload yields missing nodes and empty lists")
    void nullPayload_isEmpty() {
        assertThat(options().list(null).isMissingNode()).isTrue();
        assertThat(options().declaredIds(null).isMissingNode()).isTrue();
        assertThat(options().texts(null)).isEmpty();
        assertThat(options().ids(null)).isEmpty();
    }

    @Test
    @DisplayName("ids falls back to implicit ids when the version stores none")
    void ids_withoutStoredIds_areImplicit() {
        assertThat(options().ids(json("{\"options\":[\"x\",\"y\",\"z\"]}"))).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("ids uses the stored ids when there is exactly one per option")
    void ids_withMatchingStoredIds_areUsed() {
        assertThat(options().ids(json("{\"options\":[\"x\",\"y\"],\"option_ids\":[\"q7\",\"q2\"]}")))
                .containsExactly("q7", "q2");
    }

    @Test
    @DisplayName("ids ignores a stored array whose size does not match the list")
    void ids_withMismatchedStoredIds_fallBackToImplicit() {
        assertThat(options().ids(json("{\"options\":[\"x\",\"y\",\"z\"],\"option_ids\":[\"q7\"]}")))
                .containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("texts keeps value nodes as text and serializes object options")
    void texts_handlesValueAndObjectNodes() {
        final List<String> texts = options().texts(json("{\"options\":[\"x\",3,{\"k\":1}]}"));

        assertThat(texts).containsExactly("x", "3", "{\"k\":1}");
    }

    @Test
    @DisplayName("texts is empty when the field is not an array")
    void texts_nonArray_isEmpty() {
        assertThat(options().texts(json("{\"options\":\"not-a-list\"}"))).isEmpty();
    }
}
