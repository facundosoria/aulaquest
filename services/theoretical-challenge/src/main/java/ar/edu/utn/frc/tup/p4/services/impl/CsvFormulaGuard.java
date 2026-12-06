package ar.edu.utn.frc.tup.p4.services.impl;

import java.util.regex.Pattern;

/**
 * BAN-02 - Evita que una planilla tome como formula un texto exportado a CSV, sin perderlo al reimportar.
 *
 * <p>Excel y LibreOffice interpretan como formula la celda que empieza con {@code =}, {@code +}, {@code -} o
 * {@code @} (CSV injection). Al exportar se antepone un apostrofo, que la planilla muestra como texto; al
 * importar se quita uno. Para que la ida y vuelta sea exacta tambien se protege un texto que ya empezaba con
 * apostrofos seguidos de esos caracteres: {@code '=x} sale {@code ''=x} y vuelve como {@code '=x}.</p>
 */
final class CsvFormulaGuard {

    /** El caracter que la planilla entiende como "esto es texto". */
    static final String APOSTROPHE = "'";

    /** Apostrofos opcionales seguidos de un caracter que abre una formula. */
    private static final Pattern FORMULA_START = Pattern.compile("^'*[=+@-]");

    /** Lo mismo, con al menos un apostrofo: lo que agrego {@link #guard(String)}. */
    private static final Pattern GUARDED_START = Pattern.compile("^'+[=+@-]");

    private CsvFormulaGuard() {
    }

    /**
     * Protege un texto para escribirlo en el CSV.
     *
     * @param text el texto de la celda
     * @return el texto con un apostrofo adelante si podia leerse como formula; si no, igual
     */
    static String guard(final String text) {
        return FORMULA_START.matcher(text).find() ? APOSTROPHE + text : text;
    }

    /**
     * Quita la proteccion al leer una celda del CSV.
     *
     * @param cell el valor leido
     * @return el valor sin el apostrofo que agrego la exportacion; si no lo tenia, igual
     */
    static String unguard(final String cell) {
        return GUARDED_START.matcher(cell).find() ? cell.substring(APOSTROPHE.length()) : cell;
    }
}
