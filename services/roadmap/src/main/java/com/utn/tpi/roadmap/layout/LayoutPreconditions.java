package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Precondiciones HTTP del layout y normalización de etiquetas de revisión (RFC 9110).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition"})
public final class LayoutPreconditions {

    /** Prefijo de etiqueta débil HTTP. */
    private static final String WEAK_PREFIX = "W/";
    /** Carácter de comilla. */
    private static final String QUOTE = "\"";
    /** Comodín que no está permitido para el layout. */
    private static final String WILDCARD = "*";
    /** Longitud mínima para contener comillas de apertura y cierre. */
    private static final int MIN_QUOTED_LENGTH = 2;

    private LayoutPreconditions() {
    }

    /**
     * Comprueba si la cabecera If-Match coincide con la etiqueta esperada.
     * No acepta el comodín '*' porque el layout siempre existe y usarlo
     * eludiría la protección contra modificaciones concurrentes.
     *
     * @param supplied valor de If-Match
     * @param expected etiqueta actual
     * @return true si coincide con la etiqueta esperada
     */
    public static boolean matchesTag(String supplied, String expected) {
        if (supplied == null || supplied.isBlank() || expected == null) {
            return false;
        }
        String normExpected = normalizeTag(expected);
        if (normExpected.isEmpty()) {
            return false;
        }
        for (String item : supplied.split(",")) {
            String trimmed = item.trim();
            if (WILDCARD.equals(trimmed)) {
                continue;
            }
            if (!trimmed.isEmpty() && normalizeTag(trimmed).equals(normExpected)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Normaliza una etiqueta retirando W/ y comillas circundantes.
     *
     * @param tag etiqueta con o sin indicador débil
     * @return etiqueta limpia
     */
    public static String normalizeTag(String tag) {
        if (tag == null) {
            return "";
        }
        String s = tag.trim();
        if (s.regionMatches(true, 0, WEAK_PREFIX, 0, WEAK_PREFIX.length())) {
            s = s.substring(WEAK_PREFIX.length()).trim();
        }
        if (s.startsWith(QUOTE) && s.endsWith(QUOTE) && s.length() >= MIN_QUOTED_LENGTH) {
            s = s.substring(1, s.length() - 1);
        }
        return s;
    }

    /**
     * Exige que la cabecera If-Match coincida con la etiqueta esperada.
     *
     * @param supplied valor de If-Match
     * @param expected etiqueta esperada
     */
    public static void requireMatch(String supplied, String expected) {
        if (supplied == null || supplied.isBlank()) {
            throw new ApiException(HttpStatus.PRECONDITION_REQUIRED, "layout.precondition-required");
        }
        if (!matchesTag(supplied, expected)) {
            throw new ApiException(HttpStatus.PRECONDITION_FAILED, "layout.precondition-failed");
        }
    }
}
