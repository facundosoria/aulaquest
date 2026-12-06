package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.models.EditClassification.ERRATUM;
import static ar.edu.utn.frc.tup.p4.models.EditClassification.RECALCULATION;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU48 #4831 - Extra (CI-67): cada tipo de cambio, en cada tipo de pregunta, con su clasificacion
 * esperada. Es la mitigacion del riesgo de la HU: que un cambio de clave quede como errata por un
 * campo que el diff no mira.
 *
 * <p>Las versiones pasan antes por {@link OptionIdAssigner}, como en el servicio: el profesor que
 * edita desde el front de hoy no manda ids.</p>
 */
class ItemEditClassificationTableTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final ItemEditClassifier classifier = new ItemEditClassifier();

    /** Un caso: la version antes, la version despues y lo que se espera. */
    private record Edit(ItemType type, String change, String before, String after, EditClassification expected) {

        @Override
        public String toString() {
            return type + " · " + change + " → " + expected;
        }
    }

    private static Edit edit(final ItemType type, final String change, final String before, final String after,
                             final EditClassification expected) {
        return new Edit(type, change, before, after, expected);
    }

    /**
     * Cada version se escribe como {@code enunciado|payload|criterion}.
     *
     * @return la tabla
     */
    static Stream<Arguments> table() {
        return Stream.of(
                // Opcion multiple
                edit(ItemType.MULTIPLE_CHOICE, "solo enunciado",
                        "Lenguaje de la JVM?|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}",
                        "Lenguaje de la JVM?!|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}", ERRATUM),
                edit(ItemType.MULTIPLE_CHOICE, "texto de una opcion",
                        "E|{\"options\":[\"Jaba\",\"Go\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}", ERRATUM),
                edit(ItemType.MULTIPLE_CHOICE, "cual es la correcta",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":1}", RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "pesos por opcion",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"weights\":[100,0]}",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"weights\":[50,50]}", RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "correctas de todo o nada",
                        "E|{\"options\":[\"a\",\"b\",\"c\"]}|{\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"},\"correct_indexes\":[0,1]}",
                        "E|{\"options\":[\"a\",\"b\",\"c\"]}|{\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"},\"correct_indexes\":[0,2]}",
                        RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "mismas correctas en otro orden",
                        "E|{\"options\":[\"a\",\"b\",\"c\"]}|{\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"},\"correct_indexes\":[0,1]}",
                        "E|{\"options\":[\"a\",\"b\",\"c\"]}|{\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"},\"correct_indexes\":[1,0]}",
                        ERRATUM),
                edit(ItemType.MULTIPLE_CHOICE, "modo de correccion",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":-100}}",
                        RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "agregar una opcion",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Java\",\"Go\",\"C\"]}|{\"correct_index\":0}", RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "quitar una opcion",
                        "E|{\"options\":[\"Java\",\"Go\",\"C\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}", RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "reordenar opciones",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Go\",\"Java\"]}|{\"correct_index\":1}", RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "un campo desconocido en la clave",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0,\"bonus\":1}", RECALCULATION),
                edit(ItemType.MULTIPLE_CHOICE, "un campo desconocido en el payload",
                        "E|{\"options\":[\"Java\",\"Go\"]}|{\"correct_index\":0}",
                        "E|{\"options\":[\"Java\",\"Go\"],\"shuffle\":true}|{\"correct_index\":0}", RECALCULATION),
                // Verdadero o falso
                edit(ItemType.TRUE_FALSE, "solo enunciado", "Java compila|{}|{\"correct_value\":true}",
                        "Java compila a bytecode|{}|{\"correct_value\":true}", ERRATUM),
                edit(ItemType.TRUE_FALSE, "la clave", "E|{}|{\"correct_value\":true}", "E|{}|{\"correct_value\":false}",
                        RECALCULATION),
                // Emparejar
                edit(ItemType.MATCHING, "solo enunciado", matching("Empareje", "Java", "JVM", "JVM"),
                        matching("Empareje:", "Java", "JVM", "JVM"), ERRATUM),
                edit(ItemType.MATCHING, "texto de un elemento, con su par al dia",
                        matching("E", "Jaba", "JVM", "JVM"), matching("E", "Java", "JVM", "JVM"), ERRATUM),
                edit(ItemType.MATCHING, "cambiar un par", matching("E", "Java", "JVM", "JVM"),
                        matching("E", "Java", "JVM", "nativo"), RECALCULATION),
                edit(ItemType.MATCHING, "pares en otro orden",
                        "E|{\"left\":[\"Java\",\"Go\"],\"right\":[\"JVM\",\"nativo\"]}"
                                + "|{\"pairs\":[{\"left\":\"Java\",\"right\":\"JVM\"},{\"left\":\"Go\",\"right\":\"nativo\"}]}",
                        "E|{\"left\":[\"Java\",\"Go\"],\"right\":[\"JVM\",\"nativo\"]}"
                                + "|{\"pairs\":[{\"left\":\"Go\",\"right\":\"nativo\"},{\"left\":\"Java\",\"right\":\"JVM\"}]}",
                        ERRATUM),
                // Ordenar
                edit(ItemType.ORDERING, "solo enunciado", "Ordene|{\"items\":[\"uno\",\"dos\"]}|{\"order\":[\"uno\",\"dos\"]}",
                        "Ordene de menor a mayor|{\"items\":[\"uno\",\"dos\"]}|{\"order\":[\"uno\",\"dos\"]}", ERRATUM),
                edit(ItemType.ORDERING, "texto de un elemento, con el orden al dia",
                        "E|{\"items\":[\"uno\",\"dso\"]}|{\"order\":[\"uno\",\"dso\"]}",
                        "E|{\"items\":[\"uno\",\"dos\"]}|{\"order\":[\"uno\",\"dos\"]}", ERRATUM),
                edit(ItemType.ORDERING, "el orden correcto",
                        "E|{\"items\":[\"uno\",\"dos\"]}|{\"order\":[\"uno\",\"dos\"]}",
                        "E|{\"items\":[\"uno\",\"dos\"]}|{\"order\":[\"dos\",\"uno\"]}", RECALCULATION),
                // Respuesta corta: la lista de texto exacto
                edit(ItemType.SHORT_ANSWER, "solo enunciado", "Capital?|{}|{\"answers\":[\"Madrid\"]}",
                        "Capital de Espana?|{}|{\"answers\":[\"Madrid\"]}", ERRATUM),
                edit(ItemType.SHORT_ANSWER, "la lista de texto exacto", "E|{}|{\"answers\":[\"Madrid\"]}",
                        "E|{}|{\"answers\":[\"Madrid\",\"madrid\"]}", RECALCULATION),
                // Numerica
                edit(ItemType.NUMERIC, "solo enunciado", "Cuanto?|{}|{\"expected_value\":10,\"tolerance\":0.5}",
                        "Cuanto da?|{}|{\"expected_value\":10,\"tolerance\":0.5}", ERRATUM),
                edit(ItemType.NUMERIC, "la tolerancia", "E|{}|{\"expected_value\":10,\"tolerance\":0.5}",
                        "E|{}|{\"expected_value\":10,\"tolerance\":1}", RECALCULATION),
                // Palabra perdida
                edit(ItemType.MISSING_WORD, "el texto con el hueco",
                        "E|{\"text\":\"Java compila a ___\",\"gaps\":[{\"options\":[\"bytecode\",\"C\"]}]}|{\"gaps\":[{\"correct_index\":0}]}",
                        "E|{\"text\":\"Java se compila a ___\",\"gaps\":[{\"options\":[\"bytecode\",\"C\"]}]}|{\"gaps\":[{\"correct_index\":0}]}",
                        ERRATUM),
                edit(ItemType.MISSING_WORD, "la correcta de un hueco",
                        "E|{\"text\":\"Java compila a ___\",\"gaps\":[{\"options\":[\"bytecode\",\"C\"]}]}|{\"gaps\":[{\"correct_index\":0}]}",
                        "E|{\"text\":\"Java compila a ___\",\"gaps\":[{\"options\":[\"bytecode\",\"C\"]}]}|{\"gaps\":[{\"correct_index\":1}]}",
                        RECALCULATION),
                edit(ItemType.MISSING_WORD, "las opciones de un hueco",
                        "E|{\"text\":\"Java compila a ___\",\"gaps\":[{\"options\":[\"bytecode\",\"C\"]}]}|{\"gaps\":[{\"correct_index\":0}]}",
                        "E|{\"text\":\"Java compila a ___\",\"gaps\":[{\"options\":[\"bytecode\",\"Go\"]}]}|{\"gaps\":[{\"correct_index\":0}]}",
                        RECALCULATION),
                // Cloze
                edit(ItemType.CLOZE, "solo enunciado", "Complete|{\"text\":\"{1}\"}|{\"blanks\":[{\"answer\":\"x\"}]}",
                        "Complete el texto|{\"text\":\"{1}\"}|{\"blanks\":[{\"answer\":\"x\"}]}", ERRATUM),
                edit(ItemType.CLOZE, "un hueco", "E|{\"text\":\"{1}\"}|{\"blanks\":[{\"answer\":\"x\"}]}",
                        "E|{\"text\":\"{1}\"}|{\"blanks\":[{\"answer\":\"y\"}]}", RECALCULATION),
                // Calculadas
                edit(ItemType.CALCULATED, "solo enunciado", "Area con {b}|{}|{\"formula\":\"b*2\"}",
                        "Area del cuadrado con {b}|{}|{\"formula\":\"b*2\"}", ERRATUM),
                edit(ItemType.CALCULATED, "la formula", "E|{}|{\"formula\":\"b*2\"}", "E|{}|{\"formula\":\"b*b\"}", RECALCULATION),
                edit(ItemType.CALCULATED_SIMPLE, "la formula", "E|{}|{\"formula\":\"x+1\"}", "E|{}|{\"formula\":\"x+2\"}",
                        RECALCULATION),
                edit(ItemType.CALCULATED_MULTIPLE_CHOICE, "los distractores", "E|{}|{\"formula\":\"x\",\"distractors\":3}",
                        "E|{}|{\"formula\":\"x\",\"distractors\":4}", RECALCULATION),
                // Arrastrar y soltar
                edit(ItemType.DRAG_AND_DROP_MARKERS, "solo enunciado",
                        "Ubique|{\"markers\":[\"A\"]}|{\"matches\":[{\"marker_index\":0,\"zone_id\":\"z1\"}]}",
                        "Ubique la marca|{\"markers\":[\"A\"]}|{\"matches\":[{\"marker_index\":0,\"zone_id\":\"z1\"}]}", ERRATUM),
                edit(ItemType.DRAG_AND_DROP_MARKERS, "la zona correcta",
                        "E|{\"markers\":[\"A\"]}|{\"matches\":[{\"marker_index\":0,\"zone_id\":\"z1\"}]}",
                        "E|{\"markers\":[\"A\"]}|{\"matches\":[{\"marker_index\":0,\"zone_id\":\"z2\"}]}", RECALCULATION),
                edit(ItemType.DRAG_AND_DROP_IMAGE, "la imagen",
                        "E|{\"markers\":[\"A\"],\"image_url\":\"http://x/1.png\"}|{\"matches\":[]}",
                        "E|{\"markers\":[\"A\"],\"image_url\":\"http://x/2.png\"}|{\"matches\":[]}", RECALCULATION),
                // Respuesta abierta: la rubrica
                edit(ItemType.OPEN_ANSWER, "la consigna",
                        "E|{\"instructions\":\"Explique\"}|{\"rubric\":\"claridad\"}",
                        "E|{\"instructions\":\"Explique en dos lineas\"}|{\"rubric\":\"claridad\"}", ERRATUM),
                edit(ItemType.OPEN_ANSWER, "la rubrica",
                        "E|{\"instructions\":\"Explique\"}|{\"rubric\":\"claridad\"}",
                        "E|{\"instructions\":\"Explique\"}|{\"rubric\":\"claridad y ejemplos\"}", RECALCULATION),
                // Cambio de tipo
                edit(ItemType.SHORT_ANSWER, "cambiar el tipo", "E|{}|{\"answers\":[\"Madrid\"]}",
                        "E|{}|{\"answers\":[\"Madrid\"]}", RECALCULATION)
        ).map(Arguments::of);
    }

    private static String matching(final String statement, final String left, final String right, final String pair) {
        return statement + "|{\"left\":[\"" + left + "\"],\"right\":[\"JVM\",\"nativo\"]}"
                + "|{\"pairs\":[{\"left\":\"" + left + "\",\"right\":\"" + pair + "\"}]}";
    }

    @ParameterizedTest(name = "HU48 Extra (CI-67): {0}")
    @MethodSource("table")
    void eachChangeHasItsClassification(final Edit edit) {
        final ItemVersionView before = version(edit.type(), edit.before(), List.of());
        final ItemType afterType = "cambiar el tipo".equals(edit.change()) ? ItemType.NUMERIC : edit.type();
        final ItemVersionView after = version(afterType, edit.after(), List.of(before));

        assertThat(classifier.classify(before, after)).isEqualTo(edit.expected());
    }

    @Test
    @DisplayName("HU48 Extra: la tabla cubre todos los tipos que se editan por el banco")
    void theTableCoversEveryEditableType() {
        final Set<ItemType> covered = table().map(arguments -> ((Edit) arguments.get()[0]).type())
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(ItemType.class)));

        // RANDOM_MATCHING no se crea ni se edita por el banco: lo arma el generador (HU37).
        assertThat(covered).containsAll(EnumSet.complementOf(EnumSet.of(ItemType.RANDOM_MATCHING)));
    }

    private static ItemVersionView version(final ItemType type, final String spec, final List<ItemVersionView> history) {
        final String[] parts = spec.split("\\|", -1);
        return new ItemVersionView(type, parts[0],
                OptionIdAssigner.assign(type, MAPPER.readTree(parts[1]), history), MAPPER.readTree(parts[2]));
    }
}
