package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.impl.ItemRowMapper.NumberNotation;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * HU108 - El valor de una celda de un XLSX, y como se lee y se nombra una celda.
 *
 * @param value  el texto, o el numero sin separador de miles y con punto decimal
 * @param number si la celda es numerica en Excel
 * @param error  si la celda tiene un error de Excel ({@code #N/A}, {@code #DIV/0!})
 */
record XlsxCell(String value, boolean number, boolean error) {

    /** Cuantas letras tiene el abecedario de las columnas de Excel. */
    private static final int LETTERS = 26;

    /**
     * Una celda de texto.
     *
     * @param value el texto
     * @return la celda
     */
    static XlsxCell ofText(final String value) {
        return new XlsxCell(value, false, false);
    }

    /**
     * Una celda numerica, con el valor que guarda Excel: un double escrito con hasta 17 cifras.
     *
     * <p>Se pasa por {@link BigDecimal#valueOf(double)}, que lo escribe con las cifras justas: Excel guarda
     * {@code 3.142} y no {@code 3.1419999999999999}.</p>
     *
     * @param raw el valor guardado, o vacio
     * @return la celda, en blanco si no tiene valor
     */
    static XlsxCell ofNumber(final String raw) {
        if (raw.isBlank()) {
            return ofText("");
        }
        try {
            return new XlsxCell(BigDecimal.valueOf(Double.parseDouble(raw)).stripTrailingZeros().toPlainString(),
                    true, false);
        } catch (NumberFormatException notANumber) {
            return ofText(raw);
        }
    }

    /**
     * Una celda con un error de Excel.
     *
     * @return la celda, sin valor
     */
    static XlsxCell ofError() {
        return new XlsxCell("", false, true);
    }

    /**
     * Si la celda no tiene nada: una celda con error tiene algo, aunque no tenga valor.
     *
     * @return {@code true} si esta vacia
     */
    boolean isBlank() {
        return !error && value.isBlank();
    }

    /**
     * Un numero escrito como texto en una celda: una celda con formato de texto, o pegada desde otro lado.
     *
     * <p>No se sabe con que convencion se escribio, asi que se lee con las dos. Si solo una lo puede leer
     * ({@code 3,5} o {@code 1.234,5}), o las dos dan lo mismo ({@code 42}), ese es el numero. Si dan numeros
     * distintos ({@code 1.000}: mil en espanol, uno en ingles) es ambiguo. Si ninguna lo puede leer, queda tal
     * cual y lo rechaza {@link ItemRowMapper} como cualquier numero mal escrito.</p>
     *
     * @param written el texto de la celda, sin espacios en los bordes
     * @return el numero en {@link NumberNotation#DECIMAL_POINT}, el texto si ninguna convencion lo lee, o vacio
     *         si es ambiguo
     */
    static Optional<String> numberOfText(final String written) {
        final Optional<BigDecimal> spanish = NumberNotation.DECIMAL_COMMA.read(written);
        final Optional<BigDecimal> english = NumberNotation.DECIMAL_POINT.read(written);
        if (spanish.isPresent() && english.isPresent() && spanish.get().compareTo(english.get()) != 0) {
            return Optional.empty();
        }
        return Optional.of(spanish.or(() -> english).map(BigDecimal::toPlainString).orElse(written));
    }

    /**
     * La posicion de una columna a partir de la referencia de la celda.
     *
     * @param reference la referencia, como {@code AB12}
     * @return la posicion desde 0 ({@code A} es 0, {@code AB} es 27)
     */
    static int columnOf(final String reference) {
        int position = 0;
        for (final char character : reference.toCharArray()) {
            if (!Character.isLetter(character)) {
                break;
            }
            position = position * LETTERS + Character.toUpperCase(character) - 'A' + 1;
        }
        return position - 1;
    }

    /**
     * La letra con la que el profesor reconoce una columna en Excel.
     *
     * @param position la posicion desde 0
     * @return la letra, como {@code A} o {@code AB}
     */
    static String letterOf(final int position) {
        final StringBuilder letters = new StringBuilder();
        for (int remaining = position + 1; remaining > 0; remaining = (remaining - 1) / LETTERS) {
            letters.insert(0, (char) ('A' + (remaining - 1) % LETTERS));
        }
        return letters.toString();
    }
}
