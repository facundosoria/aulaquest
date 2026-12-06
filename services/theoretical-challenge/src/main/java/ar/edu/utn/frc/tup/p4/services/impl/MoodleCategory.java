package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * La categoria de Moodle de una pregunta, llevada a la categoria y subcategoria del banco.
 *
 * <p>Moodle escribe la ruta entera ({@code $course$/top/Programacion/Pilas}) en Moodle XML y en GIFT, y escapa una
 * barra dentro de un nombre como {@code //}. El contexto ({@code $course$}) y la raiz {@code top} no son categorias
 * del profesor y se descartan. Tampoco lo es la categoria por defecto que Moodle crea en cada curso
 * ({@code Default for ...} o {@code Por defecto en ...}): Moodle pone ahi adentro las que crea el profesor, asi que
 * contarla correria toda la estructura un nivel. El banco tiene dos niveles: el primero es la categoria y el segundo la subcategoria;
 * los niveles de mas abajo no tienen lugar y se ignoran, asi que la pregunta queda en la subcategoria.</p>
 *
 * @param category    la categoria, o {@code null} si la ruta no tiene ninguna
 * @param subcategory la subcategoria, o {@code null}
 */
record MoodleCategory(String category, String subcategory) {

    /** Sin categoria: la de una pregunta antes de la primera categoria del archivo. */
    static final MoodleCategory NONE = new MoodleCategory(null, null);

    /** El separador de niveles: una barra que no es parte de un {@code //}. */
    private static final Pattern SEPARATOR = Pattern.compile("(?<!/)/(?!/)");

    /** El contexto de Moodle con el que empieza una ruta ({@code $course$}, {@code $system$}...). */
    private static final Pattern CONTEXT = Pattern.compile("\\$\\w+\\$");

    /** La raiz de las categorias de un contexto desde Moodle 3.5. */
    private static final String TOP = "top";

    /**
     * La categoria por defecto de un curso, en ingles y en castellano, que son los idiomas de la catedra.
     * shortcut: un Moodle en otro idioma la deja como categoria, como antes; sumar su prefijo si aparece.
     */
    private static final Pattern DEFAULT = Pattern.compile("(default for|por defecto en) .+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** El contexto con el que se exporta: las categorias del banco son de un curso. */
    private static final String COURSE_ROOT = "$course$/" + TOP;

    /**
     * Lee una ruta de Moodle.
     *
     * @param path la ruta, como la escribe Moodle
     * @return la categoria y la subcategoria, o {@link #NONE} si la ruta no tiene ninguna
     */
    static MoodleCategory of(final String path) {
        final List<String> levels = new ArrayList<>();
        for (final String level : SEPARATOR.split(path.strip())) {
            final String name = level.replace("//", "/").strip();
            if (!name.isEmpty()) {
                levels.add(name);
            }
        }
        if (!levels.isEmpty() && CONTEXT.matcher(levels.getFirst()).matches()) {
            levels.removeFirst();
        }
        if (!levels.isEmpty() && TOP.equalsIgnoreCase(levels.getFirst())) {
            levels.removeFirst();
        }
        if (!levels.isEmpty() && DEFAULT.matcher(levels.getFirst()).matches()) {
            levels.removeFirst();
        }
        if (levels.isEmpty()) {
            return NONE;
        }
        return new MoodleCategory(levels.getFirst(), levels.size() > 1 ? levels.get(1) : null);
    }

    /**
     * Rechaza una pregunta cuya categoria o subcategoria empieza o termina con {@code /}: escapada queda junto al
     * separador ({@code A///B}) y Moodle, igual que {@link #of}, ya no sabria donde termina cada nivel. Tambien una
     * categoria que se llama como la categoria por defecto de Moodle: {@link #of} la descarta al volver a importar, y la
     * pregunta quedaria un nivel mas arriba.
     *
     * @param question la pregunta a exportar
     * @param format   el formato destino, GIFT o Moodle XML
     */
    static void requireSeparable(final ItemExportQuestion question, final String format) {
        for (final String name : new String[] {question.category(), question.subcategory()}) {
            if (name != null && (name.startsWith("/") || name.endsWith("/"))) {
                throw ItemExportCompatibility.rejected(question, format, "la categoria o subcategoria '" + name
                        + "' empieza o termina con /, que Moodle confunde con el separador de niveles; renombrala");
            }
        }
        if (question.category() != null && DEFAULT.matcher(question.category()).matches()) {
            throw ItemExportCompatibility.rejected(question, format, "la categoria '" + question.category()
                    + "' se llama como la categoria por defecto de Moodle, que se descarta al importar; renombrala");
        }
    }

    /**
     * La ruta de Moodle de una categoria del banco, para exportarla.
     *
     * @param category    la categoria, o {@code null}
     * @param subcategory la subcategoria, o {@code null}
     * @return la ruta; sin categoria, la raiz del curso, que deja las preguntas que siguen sin categoria
     */
    static String pathOf(final String category, final String subcategory) {
        if (category == null) {
            return COURSE_ROOT;
        }
        final String path = COURSE_ROOT + "/" + category.replace("/", "//");
        return subcategory == null ? path : path + "/" + subcategory.replace("/", "//");
    }
}
