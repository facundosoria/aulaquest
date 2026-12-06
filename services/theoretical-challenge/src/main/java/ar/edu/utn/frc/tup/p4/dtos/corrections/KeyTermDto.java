package ar.edu.utn.frc.tup.p4.dtos.corrections;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * llm 4.109.0 - Un termino clave que el profesor deja al corregir una pregunta abierta, con las otras formas que
 * cuentan como el. El Tema 07 lo compara por raiz, como las respuestas; uno de varias palabras cuenta cuando estan
 * todas.
 *
 * @param term     el termino como lo escribe el profesor
 * @param synonyms sus sinonimos; vacia o ausente si no tiene
 */
@Schema(description = "Termino clave del profesor para el corrector sin IA, con sus sinonimos")
public record KeyTermDto(

        @Schema(description = "El termino, como lo ve el profesor en la sugerencia", example = "sube",
                maxLength = KeyTermDto.MAX_LENGTH)
        @NotBlank(message = "correction.key_terms.term.required")
        @Size(max = KeyTermDto.MAX_LENGTH, message = "correction.key_terms.term.too_long")
        String term,

        @ArraySchema(arraySchema = @Schema(description = "Otras formas que cuentan como el termino",
                nullable = true), maxItems = KeyTermDto.MAX_SYNONYMS,
                schema = @Schema(example = "aumenta", maxLength = KeyTermDto.MAX_LENGTH))
        @Size(max = KeyTermDto.MAX_SYNONYMS, message = "correction.key_terms.synonyms.too_many")
        List<@NotBlank(message = "correction.key_terms.synonym.required")
                @Size(max = KeyTermDto.MAX_LENGTH, message = "correction.key_terms.synonym.too_long") String> synonyms) {

    /** El largo maximo de un termino o de un sinonimo (contrato del Tema 07, {@code OpenAnswerKeyTerm}). */
    public static final int MAX_LENGTH = 100;

    /** Los sinonimos que acepta cada termino (contrato del Tema 07). */
    public static final int MAX_SYNONYMS = 10;

    /**
     * Sin sinonimos, lista vacia: asi se guarda y viaja siempre igual. Acepta un elemento {@code null} para que la
     * validacion lo rechace con su ruta en vez de fallar aca.
     *
     * @param term     el termino
     * @param synonyms sus sinonimos, o {@code null}
     */
    public KeyTermDto {
        synonyms = copyOf(synonyms);
    }

    private static List<String> copyOf(final List<String> synonyms) {
        return synonyms == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(synonyms));
    }

    /**
     * El termino recortado, con sus sinonimos recortados, sin vacios ni repetidos ni iguales al termino.
     *
     * @return el termino listo para guardar
     */
    public KeyTermDto normalized() {
        final String clean = term == null ? "" : term.strip();
        return new KeyTermDto(clean, synonyms.stream()
                .filter(synonym -> synonym != null && !synonym.isBlank())
                .map(String::strip)
                .filter(synonym -> !synonym.equalsIgnoreCase(clean))
                .distinct()
                .toList());
    }
}
