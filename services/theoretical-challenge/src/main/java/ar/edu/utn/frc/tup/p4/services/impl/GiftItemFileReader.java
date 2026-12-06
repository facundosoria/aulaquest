package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * HU109 - Lee las preguntas de un archivo GIFT, el formato de texto de Moodle (#8220).
 *
 * <p>Es un lector mas del diseno por formato: la importacion, el endpoint y la respuesta no cambian. Admite
 * {@code .gift} y {@code .txt}, porque Moodle exporta GIFT como {@code .txt}. Las preguntas van separadas por una linea
 * en blanco; las lineas que empiezan con {@code //} son comentarios y las de {@code $CATEGORY:} fijan la categoria y
 * subcategoria del banco de las preguntas que siguen ({@link MoodleCategory}). Cada pregunta la lee
 * {@link GiftQuestionParser} y la lleva al banco {@link MoodleQuestionMapper}.</p>
 *
 * <p>Solo UTF-8, con o sin BOM, igual que el CSV ({@link Utf8Text}). Un archivo sin ninguna pregunta con llaves no es
 * GIFT, y se rechaza entero en lugar de informar cada parrafo como una pregunta rota.</p>
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class GiftItemFileReader implements ItemFileReader {

    /** La extension propia del formato. */
    static final String EXTENSION = "gift";

    /** La extension con la que Moodle exporta GIFT. */
    static final String TEXT_EXTENSION = "txt";

    /** El comienzo de un comentario. */
    private static final String COMMENT = "//";

    /** El comienzo de una linea de categoria de Moodle. */
    static final String CATEGORY = "$CATEGORY:";

    /**
     * Lee archivos {@code .gift} y {@code .txt}.
     *
     * @return {@code gift} y {@code txt}
     */
    @Override
    public Set<String> extensions() {
        return Set.of(EXTENSION, TEXT_EXTENSION);
    }

    /**
     * Lee cada pregunta del archivo, en orden.
     *
     * @param content el contenido del archivo
     * @return una entrada por pregunta
     * @throws org.springframework.web.server.ResponseStatusException 400 si no esta en UTF-8, esta vacio o no es GIFT
     */
    @Override
    public List<FileEntry> read(final byte[] content) {
        final List<Block> questions = questionsOf(Utf8Text.decode(content));
        if (questions.isEmpty()) {
            throw FileRejections.of(FileRejections.EMPTY, "");
        }
        if (questions.stream().noneMatch(question -> GiftQuestionParser.indexOfUnescaped(question.text(), "{", 0) >= 0)) {
            throw FileRejections.of(FileRejections.MALFORMED, "");
        }
        final List<FileEntry> entries = new ArrayList<>();
        for (int index = 0; index < questions.size(); index++) {
            final Block question = questions.get(index);
            entries.add(MoodleQuestionMapper.map(GiftQuestionParser.parse(index + 1L, question.text()))
                    .inCategory(question.category().category(), question.category().subcategory()));
        }
        return entries;
    }

    /**
     * El texto de cada pregunta, sin comentarios, con la categoria que le toca.
     *
     * @param text el archivo
     * @return una entrada por bloque separado por lineas en blanco
     */
    private static List<Block> questionsOf(final String text) {
        final List<Block> questions = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        MoodleCategory category = MoodleCategory.NONE;
        for (final String line : text.split("\\R", -1)) {
            final String stripped = line.strip();
            if (stripped.startsWith(COMMENT)) {
                continue;
            }
            if (stripped.startsWith(CATEGORY)) {
                // La categoria nueva vale desde la pregunta que sigue, no para la que se estaba leyendo.
                flush(current, category, questions);
                category = MoodleCategory.of(stripped.substring(CATEGORY.length()));
            } else if (stripped.isEmpty()) {
                flush(current, category, questions);
            } else {
                current.append(line).append('\n');
            }
        }
        flush(current, category, questions);
        return questions;
    }

    private static void flush(final StringBuilder current, final MoodleCategory category, final List<Block> questions) {
        if (!current.toString().isBlank()) {
            questions.add(new Block(current.toString(), category));
        }
        current.setLength(0);
    }

    /**
     * Una pregunta del archivo, todavia sin leer.
     *
     * @param text     el texto de la pregunta
     * @param category la categoria del ultimo {@code $CATEGORY:} anterior
     */
    private record Block(String text, MoodleCategory category) {
    }
}
