package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.grading.RoscoPolicy;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Corrige preguntas de respuesta corta (HU41, HU75): por defecto (HU41), acierta si la
 * respuesta del alumno, normalizada, coincide de forma exacta con alguna de las cadenas
 * aceptadas en {@code criterion.answers} (HU37). Opcionalmente (HU75), si
 * {@code criterion.fuzzy_tolerance} está habilitado (true), se aplica tolerancia adaptativa
 * por distancia de Levenshtein.
 *
 * <p>La normalización descarta marcas diacríticas/tildes (vía NFD), ignora mayúsculas y minúsculas,
 * y recorta los espacios de los extremos: es la misma regla de negocio que HU37 declara para este
 * tipo. Esto permite que respuestas ingresadas sin tilde en teclados extranjeros (por ejemplo,
 * 'diseno' frente a 'Diseño') coincidan con la respuesta esperada.</p>
 *
 * <p>La regla es todo o nada: devuelve 1 si acierta y 0 en cualquier otro caso. Una respuesta
 * que no es texto no acierta.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class ShortAnswerCorrector implements Corrector {

    /** Marcas diacríticas (tildes, diéresis) que la normalización descarta. */
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}");

    /** Umbral inferior de longitud para tolerancia cero (palabras cortas <= 4). */
    private static final int SHORT_WORD_THRESHOLD = 4;

    /** Umbral superior de longitud para tolerancia uno (palabras medianas 5..8). */
    private static final int MEDIUM_WORD_THRESHOLD = 8;

    /**
     * El tipo que corrige esta implementación.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.SHORT_ANSWER;
    }

    /**
     * Compara la respuesta del alumno, normalizada, contra cada respuesta aceptada.
     *
     * @param criterion contiene {@code answers}, un arreglo de respuestas aceptadas, y opcionalmente {@code fuzzy_tolerance}
     * @param response  contiene {@code answer}, el texto ingresado por el alumno
     * @return 1 si coincide con alguna respuesta aceptada, 0 en cualquier otro caso
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        if (response == null || !response.isObject()) {
            return BigDecimal.ZERO;
        }
        final JsonNode answerNode = response.path("answer");
        if (!answerNode.isString()) {
            return BigDecimal.ZERO;
        }

        final boolean preserveEnye = criterion.path(RoscoPolicy.PRESERVE_ENYE).asBoolean(false);
        final String given = preserveEnye ? RoscoPolicy.normalize(answerNode.stringValue()) : normalize(answerNode.stringValue());
        if (given.isEmpty()) {
            return BigDecimal.ZERO;
        }

        final boolean fuzzyEnabled = criterion.path("fuzzy_tolerance").asBoolean(false);
        for (final JsonNode accepted : criterion.path("answers")) {
            if (accepted.isString() && matches(given,
                    preserveEnye ? RoscoPolicy.normalize(accepted.stringValue()) : normalize(accepted.stringValue()), fuzzyEnabled)) {
                return BigDecimal.ONE;
            }
        }
        return BigDecimal.ZERO;
    }

    /**
     * Verifica si la respuesta dada coincide con la respuesta esperada exactamente o dentro de la tolerancia Levenshtein.
     *
     * @param given        la respuesta normalizada del estudiante
     * @param target       el texto esperado normalizado
     * @param fuzzyEnabled si la tolerancia difusa adaptativa está habilitada
     * @return true si coincide exactamente o dentro de la tolerancia permitida
     */
    private boolean matches(final String given, final String target, final boolean fuzzyEnabled) {
        if (target.isEmpty()) {
            return false;
        }
        return given.equals(target) || (fuzzyEnabled && matchesFuzzy(given, target));
    }

    /**
     * Evalúa si dos cadenas están dentro de la distancia de Levenshtein permitida según la longitud del objetivo.
     *
     * @param given  la respuesta normalizada del estudiante
     * @param target el objetivo esperado normalizado
     * @return true si la distancia es menor o igual al máximo permitido
     */
    private boolean matchesFuzzy(final String given, final String target) {
        final int maxDistance = maxAllowedDistance(target.length());
        if (maxDistance == 0 || Math.abs(given.length() - target.length()) > maxDistance) {
            return false;
        }
        return levenshteinDistance(given, target) <= maxDistance;
    }

    /**
     * Determina la tolerancia máxima de erratas según la longitud del término esperado (HU75).
     *
     * @param length longitud de la palabra esperada
     * @return 0 para palabras cortas (<=4), 1 para medianas (5..8), 2 para largas (>8)
     */
    private int maxAllowedDistance(final int length) {
        if (length <= SHORT_WORD_THRESHOLD) {
            return 0;
        }
        if (length <= MEDIUM_WORD_THRESHOLD) {
            return 1;
        }
        return 2;
    }

    /**
     * Calcula la distancia de Levenshtein entre dos cadenas.
     *
     * @param s1 primera cadena
     * @param s2 segunda cadena
     * @return número mínimo de operaciones de edición (inserción, eliminación, sustitución)
     */
    private int levenshteinDistance(final String s1, final String s2) {
        final int len1 = s1.length();
        final int len2 = s2.length();
        int[] prev = new int[len2 + 1];
        int[] curr = new int[len2 + 1];

        for (int j = 0; j <= len2; j++) {
            prev[j] = j;
        }

        for (int i = 1; i <= len1; i++) {
            curr[0] = i;
            for (int j = 1; j <= len2; j++) {
                final int cost = (s1.charAt(i - 1) == s2.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            final int[] temp = prev;
            prev = curr;
            curr = temp;
        }
        return prev[len2];
    }

    /**
     * Pasa a minúsculas, saca tildes y diacríticos vía NFD y recorta los espacios en los extremos.
     *
     * @param text el texto a normalizar
     * @return el texto normalizado
     */
    private String normalize(final String text) {
        final String withoutAccents = DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        return withoutAccents.trim().toLowerCase(Locale.ROOT);
    }
}
