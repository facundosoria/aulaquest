package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Los tipos de pregunta que entran en cada formato de archivo, en un solo lugar para importar y exportar.
 *
 * <p>Antes cada lector y cada exportador tenia su lista, y Moodle XML y GIFT importaban tipos que no exportaban. Ahora
 * cada formato lee y escribe exactamente los tipos de esta tabla, y la misma tabla es la que devuelve
 * {@code GET /items/imports/formats} para el front.</p>
 *
 * <p>Lo que no esta en un formato es porque ese formato no lo puede escribir sin cambiar la correccion: GIFT no tiene
 * sintaxis para ordenar, y las calculadas, el cloze o arrastrar y soltar no entran en una celda. JSON es el respaldo
 * completo y admite todo lo que se puede dar de alta.</p>
 */
final class ItemFileTypes {

    /** Los tipos que leen y escriben todos los formatos. */
    static final Set<ItemType> SIMPLE = Collections.unmodifiableSet(EnumSet.of(ItemType.MULTIPLE_CHOICE,
            ItemType.TRUE_FALSE, ItemType.SHORT_ANSWER, ItemType.NUMERIC, ItemType.OPEN_ANSWER));

    /** CSV y XLSX: los simples, emparejar y ordenar. */
    static final Set<ItemType> SPREADSHEET = with(SIMPLE, ItemType.MATCHING, ItemType.ORDERING);

    /** Los tipos de cada formato, por su nombre, en el orden en que los ofrece el front. */
    static final Map<String, Set<ItemType>> BY_FORMAT = byFormat();

    private ItemFileTypes() {
    }

    /**
     * Los tipos de un formato.
     *
     * @param format el nombre del formato ({@code csv}, {@code xlsx}, {@code json}, {@code xml}, {@code gift})
     * @return sus tipos, o vacio si el formato no existe
     */
    static Set<ItemType> of(final String format) {
        return BY_FORMAT.getOrDefault(format, Set.of());
    }

    private static Map<String, Set<ItemType>> byFormat() {
        final Map<String, Set<ItemType>> formats = new LinkedHashMap<>();
        formats.put(CsvItemFileReader.EXTENSION, SPREADSHEET);
        formats.put(XlsxItemFileReader.EXTENSION, SPREADSHEET);
        // RANDOM_MATCHING no se da de alta a mano: el alta lo rechaza siempre, venga de donde venga.
        final Set<ItemType> creatable = EnumSet.allOf(ItemType.class);
        creatable.remove(ItemType.RANDOM_MATCHING);
        formats.put(JsonItemFileReader.EXTENSION, Collections.unmodifiableSet(creatable));
        formats.put(MoodleXmlItemFileReader.EXTENSION, with(SIMPLE, ItemType.MATCHING, ItemType.ORDERING));
        formats.put(GiftItemFileReader.EXTENSION, with(SIMPLE, ItemType.MATCHING));
        return Collections.unmodifiableMap(formats);
    }

    private static Set<ItemType> with(final Set<ItemType> base, final ItemType first, final ItemType... rest) {
        final Set<ItemType> types = EnumSet.copyOf(base);
        types.add(first);
        Collections.addAll(types, rest);
        return Collections.unmodifiableSet(types);
    }
}
