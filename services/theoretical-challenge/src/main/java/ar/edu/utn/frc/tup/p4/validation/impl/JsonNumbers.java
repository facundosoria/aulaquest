package ar.edu.utn.frc.tup.p4.validation.impl;

import tools.jackson.databind.JsonNode;

/**
 * Lectura defensiva de los numeros de un {@code payload} o {@code criterion} (HU90, H-01, H-02, H-04).
 *
 * <p>Jackson lee {@code 1e400} como un {@code double} infinito y {@code isNumber()} lo acepta. Un
 * numero asi rompe {@code decimalValue()} (500) o se guarda como el texto {@code "Infinity"}, que
 * despues el corrector lee como cero. Por eso un validador pregunta por un numero finito y no
 * solo por un numero.</p>
 */
final class JsonNumbers {

    private JsonNumbers() {
    }

    /**
     * Si el nodo es un numero que cabe en un {@code double} finito.
     *
     * <p>Tambien rechaza un entero exacto pero enorme (mas de 308 digitos): su {@code double} es infinito.
     * Es a proposito, porque los correctores leen estos valores como {@code double} y con ese numero
     * corregirian contra infinito.</p>
     *
     * @param node el nodo a revisar, nunca {@code null} (usar {@link JsonNode#path(String)})
     * @return true si es un numero y no es infinito ni NaN
     */
    static boolean isFinite(final JsonNode node) {
        return node.isNumber() && Double.isFinite(node.asDouble());
    }
}
