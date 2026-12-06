package ar.edu.utn.frc.tup.p4.grading;

import tools.jackson.databind.JsonNode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import tools.jackson.databind.node.ObjectNode;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** TIP-06 / HU75: transportar la politica de Rosco sin cambiar la respuesta corta general. */
public final class RoscoPolicy {
    /** Marca interna de despacho: no se persiste ni se publica. */
    public static final String PRESERVE_ENYE = "preserve_enye";
    /** Marcas que se descartan despues de proteger la enie. */
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}");

    private RoscoPolicy() {
    }

    /**
     * Comparacion de Rosco, equivalente en NFC y NFD y distinta para n y enie.
     * @param text texto ingresado
     * @return texto sin tildes de vocales, en minusculas
     */
    public static String normalize(final String text) {
        final String composed = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return DIACRITICS.matcher(Normalizer.normalize(composed, Normalizer.Form.NFD).replace("n\u0303", "ñ"))
                .replaceAll("").trim();
    }

    /**
     * Agrega la politica desde el payload confiable de la version, tambien por hueco.
     * @param type tipo de pregunta
     * @param payload metadatos de la version
     * @param criterion clave que recibe el corrector
     * @return copia para corregir, sin alterar la version guardada
     */
    public static JsonNode forGrading(final String type, final JsonNode payload, final JsonNode criterion) {
        if (!(criterion instanceof ObjectNode)) {
            return criterion;
        }
        final ObjectNode result = (ObjectNode) criterion.deepCopy();
        result.remove(PRESERVE_ENYE);
        if (ItemType.SHORT_ANSWER.name().equals(type)) {
            result.put(PRESERVE_ENYE, payload.path("letter").isString() && payload.path("mode").isString());
        } else if (ItemType.CLOZE.name().equals(type)) {
            final JsonNode blanks = result.path("blanks");
            for (int index = 0; index < blanks.size(); index++) {
                if (blanks.get(index) instanceof ObjectNode blank) {
                    blank.set("criterion", forGrading(blank.path("type").asText(""),
                            payload.path("blanks").path(index).path("payload"), blank.path("criterion")));
                }
            }
        }
        return result;
    }
}
