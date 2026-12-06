package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.Where;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.BLANKS;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.isInt;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.keys;

/**
 * H-06 - La forma de una respuesta de CLOZE: cada hueco contestado lleva su indice dentro de la version y su
 * respuesta, que tiene la forma del subtipo de ese hueco.
 *
 * <p>El subtipo vive en la clave de correccion ({@code criterion.blanks[i].type}), igual que lo leen
 * {@code ClozeCorrector} y {@code ClozePayloadValidator}. El payload guardado no lo tiene: solo la vista del
 * alumno lo copia desde la clave ({@code ClozeBlankSubtypes}).</p>
 */
final class ClozeShape {

    /** El indice de un hueco dentro de la version. */
    private static final String INDEX = "index";

    /** La respuesta de un hueco. */
    private static final String RESPONSE = "response";

    /** El primer indice de un hueco. */
    private static final int FIRST_INDEX = 0;

    /**
     * Los subtipos de hueco que se contestan: los cuatro que dibuja el front. Es mas estricto que
     * {@code ClozePayloadValidator}, que acepta cualquier subtipo con validador menos CLOZE (por ejemplo ORDERING
     * o MATCHING): un hueco asi se puede crear, pero el alumno no tiene como contestarlo, asi que no se guarda.
     */
    private static final Set<ItemType> BLANK_TYPES = EnumSet.of(ItemType.MULTIPLE_CHOICE, ItemType.TRUE_FALSE,
            ItemType.SHORT_ANSWER, ItemType.NUMERIC);

    private ClozeShape() {
    }

    /**
     * CLOZE: un indice fuera de rango, un hueco repetido o un subtipo que no se contesta dan 400.
     *
     * @param at        donde esta la respuesta
     * @param criterion la clave de la version, con el subtipo de cada hueco en {@code blanks[i].type}
     * @param response  la respuesta, ya con su clave {@code blanks} validada como objeto
     */
    static void require(final Where at, final JsonNode criterion, final JsonNode response) {
        if (!response.has(BLANKS)) {
            return;
        }
        final JsonNode blanks = response.get(BLANKS);
        if (!blanks.isArray()) {
            throw at.fail("blanks tiene que ser un arreglo de huecos");
        }
        final JsonNode keyed = criterion == null ? MissingNode.getInstance() : criterion.path(BLANKS);
        final Set<Integer> seen = new HashSet<>();
        for (final JsonNode blank : blanks) {
            blank(at, keyed, seen, blank);
        }
    }

    /**
     * Un hueco contestado: su indice, que no se repita, y su respuesta con la forma de su subtipo.
     *
     * @param at    donde esta la respuesta
     * @param keyed los huecos de la clave, con su subtipo
     * @param seen  los indices ya contestados
     * @param blank el hueco
     */
    private static void blank(final Where at, final JsonNode keyed, final Set<Integer> seen, final JsonNode blank) {
        if (!blank.isObject()) {
            throw at.fail("cada elemento de blanks tiene que ser un objeto");
        }
        keys(at, blank, Set.of(INDEX, RESPONSE), "un elemento de blanks");
        final JsonNode index = blank.path(INDEX);
        if (!isInt(index) || index.asInt() < FIRST_INDEX || index.asInt() >= keyed.size()) {
            throw at.fail("blanks.index tiene que ser un hueco de la pregunta, desde 0 hasta " + (keyed.size() - 1));
        }
        final int position = index.asInt();
        if (!seen.add(position)) {
            throw at.fail("blanks.index " + position + " viene repetido");
        }
        final ItemType subtype = subtypeOf(keyed.get(position));
        if (subtype == null || !BLANK_TYPES.contains(subtype)) {
            throw at.fail("el hueco " + position + " tiene un subtipo que no se contesta");
        }
        if (!blank.has(RESPONSE)) {
            throw at.fail("el hueco " + position + " no trae response");
        }
        AnswerShapes.check(at.blank(position), subtype, null, blank.get(RESPONSE));
    }

    /**
     * El subtipo de un hueco segun la clave.
     *
     * @param keyBlank el hueco de la clave
     * @return su subtipo, o {@code null} si falta o no es un tipo conocido
     */
    private static ItemType subtypeOf(final JsonNode keyBlank) {
        try {
            return ItemType.valueOf(keyBlank.path("type").asText(""));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
