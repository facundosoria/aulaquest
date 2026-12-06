package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** HU48 #4825 (FIX-5): cada opcion recibe un id estable y lo conserva de una version a otra. */
class OptionIdAssignerTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static JsonNode json(final String raw) {
        return MAPPER.readTree(raw);
    }

    private static ItemVersionView version(final ItemType type, final String payload) {
        return new ItemVersionView(type, "Enunciado", json(payload), json("{}"));
    }

    private static List<String> ids(final JsonNode payload, final String field) {
        return payload.path(field).valueStream().map(JsonNode::asString).toList();
    }

    @Test
    @DisplayName("HU48 FIX-5: en el alta sin ids, cada opcion recibe a, b, c en el orden cargado")
    void creationWithoutIdsAssignsLettersInOrder() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE,
                json("{\"options\":[\"Java\",\"Go\",\"Rust\"]}"), List.of());

        assertThat(ids(assigned, "option_ids")).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("HU48 FIX-5: los ids que manda el profesor se respetan tal cual")
    void declaredIdsAreKept() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE,
                json("{\"options\":[\"Java\",\"Go\"],\"option_ids\":[\"x1\",\"x2\"]}"),
                List.of(version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"Java\",\"Go\"],\"option_ids\":[\"a\",\"b\"]}")));

        assertThat(ids(assigned, "option_ids")).containsExactly("x1", "x2");
    }

    @Test
    @DisplayName("HU48 FIX-5: reordenar sin ids conserva la identidad de cada opcion por su texto")
    void reorderingWithoutIdsKeepsIdentityByText() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE,
                json("{\"options\":[\"Rust\",\"Java\",\"Go\"]}"),
                List.of(version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"Java\",\"Go\",\"Rust\"]}")));

        assertThat(ids(assigned, "option_ids")).containsExactly("c", "a", "b");
    }

    @Test
    @DisplayName("HU48 FIX-5: corregir una errata sin ids hereda el id de la misma posicion")
    void fixingATypoWithoutIdsInheritsThePositionalId() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE,
                json("{\"options\":[\"Java\",\"Go\",\"Rust\"]}"),
                List.of(version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"Java\",\"Goo\",\"Rust\"]}")));

        assertThat(ids(assigned, "option_ids")).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("HU48 FIX-5: borrar una opcion del medio no corre los ids de las demas")
    void removingAnOptionKeepsTheOthersIds() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE,
                json("{\"options\":[\"Java\",\"Rust\"]}"),
                List.of(version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"Java\",\"Go\",\"Rust\"]}")));

        assertThat(ids(assigned, "option_ids")).containsExactly("a", "c");
    }

    @Test
    @DisplayName("HU48 FIX-5 (R1): un id retirado nunca se vuelve a generar, aunque ya no este en la version anterior")
    void aRetiredIdIsNeverGeneratedAgain() {
        final List<ItemVersionView> history = List.of(
                version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"Java\",\"Go\",\"Rust\"],\"option_ids\":[\"a\",\"b\",\"c\"]}"),
                version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"Java\",\"Rust\"],\"option_ids\":[\"a\",\"c\"]}"));

        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE,
                json("{\"options\":[\"Java\",\"Rust\",\"Kotlin\"]}"), history);

        assertThat(ids(assigned, "option_ids")).containsExactly("a", "c", "d");
    }

    @Test
    @DisplayName("HU48 FIX-5: una version vieja sin ids tiene ids implicitos por posicion y se heredan")
    void legacyVersionsHaveImplicitPositionalIds() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.ORDERING,
                json("{\"items\":[\"tres\",\"uno\",\"dos\"]}"),
                List.of(version(ItemType.ORDERING, "{\"items\":[\"uno\",\"dos\",\"tres\"]}")));

        assertThat(ids(assigned, "item_ids")).containsExactly("c", "a", "b");
    }

    @Test
    @DisplayName("HU48 FIX-5: emparejar recibe ids en sus dos listas")
    void matchingGetsIdsOnBothSides() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MATCHING,
                json("{\"left\":[\"Java\",\"Go\"],\"right\":[\"JVM\",\"nativo\"]}"), List.of());

        assertThat(ids(assigned, "left_ids")).containsExactly("a", "b");
        assertThat(ids(assigned, "right_ids")).containsExactly("a", "b");
    }

    @Test
    @DisplayName("HU48 FIX-5: si cambia el tipo, la version anterior no presta sus ids")
    void aTypeChangeDoesNotInherit() {
        final JsonNode assigned = OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE,
                json("{\"options\":[\"uno\",\"dos\"]}"),
                List.of(version(ItemType.ORDERING, "{\"items\":[\"dos\",\"uno\"],\"item_ids\":[\"z\",\"y\"]}")));

        assertThat(ids(assigned, "option_ids")).containsExactly("a", "b");
    }

    @Test
    @DisplayName("HU48 FIX-5: un tipo sin opciones con identidad no se toca")
    void typesWithoutIdentifiedOptionsAreUntouched() {
        final JsonNode payload = json("{\"text\":\"Java ___ a bytecode\"}");

        assertThat(OptionIdAssigner.assign(ItemType.TRUE_FALSE, payload, List.of())).isSameAs(payload);
    }

    @Test
    @DisplayName("HU48 FIX-5: no modifica el payload que recibe")
    void doesNotMutateItsInput() {
        final JsonNode payload = json("{\"options\":[\"Java\",\"Go\"]}");

        OptionIdAssigner.assign(ItemType.MULTIPLE_CHOICE, payload, List.of());

        assertThat(payload.has("option_ids")).isFalse();
    }
}
