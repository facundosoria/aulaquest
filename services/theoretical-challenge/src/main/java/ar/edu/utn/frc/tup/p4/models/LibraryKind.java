package ar.edu.utn.frc.tup.p4.models;

/**
 * Penalizaciones (2026-11-12) - Que guarda una entrada de la biblioteca del curso (D24 T-R4).
 *
 * <p>Las penalizaciones tienen la misma forma que los criterios (clave, nombre, descripcion y, en un conjunto, peso),
 * asi que viven en las mismas tablas ({@code saved_criterion} y {@code saved_rubric}) con una columna {@code kind}
 * que las separa. Cada tipo es una biblioteca aparte: sus buscadores, sus claves y sus referencias no se cruzan, y
 * un id de un tipo pedido por la ruta del otro da el mismo 404 que uno inexistente.</p>
 *
 * <p>Ademas de separar las filas, cada tipo dice como se nombran sus campos y codigos en los errores, para que el
 * front sepa que campo arreglar en el cuerpo que mando.</p>
 */
public enum LibraryKind {

    /** D24: criterios con peso y rubricas. */
    CRITERION("criteria", "saved_criterion_id", "saved_criterion_version", "library.criterion"),

    /** Penalizaciones sueltas y conjuntos de penalizaciones. */
    PENALTY("penalties", "saved_penalty_id", "saved_penalty_version", "library.penalty");

    /** El campo de la lista en el cuerpo de una rubrica o de un conjunto. */
    private final String listField;

    /** El campo de la entrada guardada que usa cada elemento de la lista. */
    private final String idField;

    /** El campo de la version de la que partio cada elemento de la lista. */
    private final String versionField;

    /** El prefijo de los codigos de error de la entrada suelta. */
    private final String codePrefix;

    LibraryKind(final String list, final String id, final String version, final String prefix) {
        this.listField = list;
        this.idField = id;
        this.versionField = version;
        this.codePrefix = prefix;
    }

    /**
     * El campo de un elemento de la lista en los errores, por ejemplo {@code penalties[0].saved_penalty_id}.
     *
     * @param index el lugar en el pedido, base 0
     * @return la ruta del id guardado que usa
     */
    public String idAt(final int index) {
        return listField + "[" + index + "]." + idField;
    }

    /**
     * El campo de la version de un elemento de la lista en los errores.
     *
     * @param index el lugar en el pedido, base 0
     * @return la ruta de la version de la que partio
     */
    public String versionAt(final int index) {
        return listField + "[" + index + "]." + versionField;
    }

    /**
     * Un codigo de error de la entrada suelta, por ejemplo {@code library.penalty.key_taken}.
     *
     * @param rule la regla, sin prefijo
     * @return el codigo completo
     */
    public String code(final String rule) {
        return codePrefix + "." + rule;
    }
}
