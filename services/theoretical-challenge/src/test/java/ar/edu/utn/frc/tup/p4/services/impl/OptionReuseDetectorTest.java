package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** HU48 #4829 (CI-67): el id de una opcion es su identidad semantica y no se reutiliza para otra cosa. */
class OptionReuseDetectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final OptionReuseDetector detector = new OptionReuseDetector();

    private static ItemVersionView choice(final String options, final String ids, final String criterion) {
        return new ItemVersionView(ItemType.MULTIPLE_CHOICE, "Que es cierto de Java?",
                MAPPER.readTree("{\"options\":" + options + ",\"option_ids\":" + ids + "}"),
                MAPPER.readTree(criterion));
    }

    @Test
    @DisplayName("HU48 escenario 3 y CA3 (CI-67): la opcion b cambia de texto y pasa a ser la correcta: reutilizacion")
    void bdd3RewritingOptionBAndMarkingItCorrectIsAReuse() {
        final ItemVersionView before = choice("[\"Java es interpretado\",\"Java compila a bytecode\"]",
                "[\"a\",\"b\"]", "{\"correct_index\":0}");
        final ItemVersionView after = choice("[\"Java es interpretado\",\"Java no tiene recolector de basura\"]",
                "[\"a\",\"b\"]", "{\"correct_index\":1}");

        assertThat(detector.reusedOptions(List.of(before), after)).containsExactly("options/b");
    }

    @Test
    @DisplayName("HU48 (CI-67): cambiar solo el texto de una opcion es una errata, no una reutilizacion")
    void onlyTheTextChangedIsNotAReuse() {
        final ItemVersionView before = choice("[\"Java\",\"Jaba\"]", "[\"a\",\"b\"]", "{\"correct_index\":0}");
        final ItemVersionView after = choice("[\"Java\",\"Go\"]", "[\"a\",\"b\"]", "{\"correct_index\":0}");

        assertThat(detector.reusedOptions(List.of(before), after)).isEmpty();
    }

    @Test
    @DisplayName("HU48 (CI-67): cambiar solo cual es correcta es un recalculo, no una reutilizacion")
    void onlyTheRoleChangedIsNotAReuse() {
        final ItemVersionView before = choice("[\"Java\",\"Go\"]", "[\"a\",\"b\"]", "{\"correct_index\":0}");
        final ItemVersionView after = choice("[\"Java\",\"Go\"]", "[\"a\",\"b\"]", "{\"correct_index\":1}");

        assertThat(detector.reusedOptions(List.of(before), after)).isEmpty();
    }

    @Test
    @DisplayName("HU48 (CI-67): cambiar el texto y el peso de la misma opcion es una reutilizacion")
    void textAndWeightChangedIsAReuse() {
        final ItemVersionView before = choice("[\"Java\",\"Go\"]", "[\"a\",\"b\"]", "{\"weights\":[100,0]}");
        final ItemVersionView after = choice("[\"Java\",\"Kotlin\"]", "[\"a\",\"b\"]", "{\"weights\":[50,50]}");

        assertThat(detector.reusedOptions(List.of(before), after)).containsExactly("options/b");
    }

    @Test
    @DisplayName("HU48 (R1): un id retirado en v2 no puede volver en v3 con otro texto y otro papel")
    void aRetiredIdCannotComeBackWithAnotherMeaning() {
        final ItemVersionView v1 = choice("[\"Java\",\"Go\",\"Rust\"]", "[\"a\",\"b\",\"c\"]", "{\"correct_index\":1}");
        final ItemVersionView v2 = choice("[\"Java\",\"Rust\"]", "[\"a\",\"c\"]", "{\"correct_index\":0}");
        final ItemVersionView v3 = choice("[\"Java\",\"Rust\",\"Kotlin\"]", "[\"a\",\"c\",\"b\"]", "{\"correct_index\":0}");

        assertThat(detector.reusedOptions(List.of(v1, v2), v3)).containsExactly("options/b");
    }

    @Test
    @DisplayName("HU48 (R1): un id retirado puede volver si conserva su texto")
    void aRetiredIdCanComeBackWithItsText() {
        final ItemVersionView v1 = choice("[\"Java\",\"Go\"]", "[\"a\",\"b\"]", "{\"correct_index\":0}");
        final ItemVersionView v2 = choice("[\"Java\"]", "[\"a\"]", "{\"correct_index\":0}");
        final ItemVersionView v3 = choice("[\"Java\",\"Go\"]", "[\"a\",\"b\"]", "{\"correct_index\":0}");

        assertThat(detector.reusedOptions(List.of(v1, v2), v3)).isEmpty();
    }

    @Test
    @DisplayName("HU48 (CI-67): en emparejar, cambiar el texto de un elemento y su pareja es una reutilizacion")
    void matchingTextAndPartnerChangedIsAReuse() {
        final ItemVersionView before = new ItemVersionView(ItemType.MATCHING, "Empareje",
                MAPPER.readTree("{\"left\":[\"Java\",\"Go\"],\"right\":[\"JVM\",\"nativo\"],"
                        + "\"left_ids\":[\"a\",\"b\"],\"right_ids\":[\"a\",\"b\"]}"),
                MAPPER.readTree("{\"pairs\":[{\"left\":\"Java\",\"right\":\"JVM\"},{\"left\":\"Go\",\"right\":\"nativo\"}]}"));
        final ItemVersionView after = new ItemVersionView(ItemType.MATCHING, "Empareje",
                MAPPER.readTree("{\"left\":[\"Java\",\"Kotlin\"],\"right\":[\"JVM\",\"nativo\"],"
                        + "\"left_ids\":[\"a\",\"b\"],\"right_ids\":[\"a\",\"b\"]}"),
                MAPPER.readTree("{\"pairs\":[{\"left\":\"Java\",\"right\":\"nativo\"},{\"left\":\"Kotlin\",\"right\":\"JVM\"}]}"));

        assertThat(detector.reusedOptions(List.of(before), after)).contains("left/b");
    }

    @Test
    @DisplayName("HU48 (CI-67): en ordenar, cambiar el texto de un elemento y su posicion es una reutilizacion")
    void orderingTextAndPositionChangedIsAReuse() {
        final ItemVersionView before = new ItemVersionView(ItemType.ORDERING, "Ordene",
                MAPPER.readTree("{\"items\":[\"uno\",\"dos\"],\"item_ids\":[\"a\",\"b\"]}"),
                MAPPER.readTree("{\"order\":[\"uno\",\"dos\"]}"));
        final ItemVersionView after = new ItemVersionView(ItemType.ORDERING, "Ordene",
                MAPPER.readTree("{\"items\":[\"uno\",\"cero\"],\"item_ids\":[\"a\",\"b\"]}"),
                MAPPER.readTree("{\"order\":[\"cero\",\"uno\"]}"));

        assertThat(detector.reusedOptions(List.of(before), after)).containsExactly("items/b");
    }

    @Test
    @DisplayName("HU48 (CI-67): una version de otro tipo no cuenta para la reutilizacion")
    void versionsOfAnotherTypeAreIgnored() {
        final ItemVersionView ordering = new ItemVersionView(ItemType.ORDERING, "Ordene",
                MAPPER.readTree("{\"items\":[\"uno\",\"dos\"],\"item_ids\":[\"a\",\"b\"]}"),
                MAPPER.readTree("{\"order\":[\"uno\",\"dos\"]}"));
        final ItemVersionView after = choice("[\"Java\",\"Go\"]", "[\"a\",\"b\"]", "{\"correct_index\":1}");

        assertThat(detector.reusedOptions(List.of(ordering), after)).isEmpty();
    }
}
