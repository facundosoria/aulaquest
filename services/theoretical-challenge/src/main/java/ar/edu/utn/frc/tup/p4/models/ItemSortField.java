package ar.edu.utn.frc.tup.p4.models;

/**
 * Lista blanca de campos por los que se puede ordenar el listado del banco (HU58, busqueda y orden).
 *
 * <p>El {@code sort} de la API llega como {@code campo,dir}. Cada campo permitido se traduce
 * a su expresion JPQL sobre la consulta del listado, que aliasa el item como {@code i} y su
 * version vigente como {@code v}. Traducir por lista blanca evita pasar entrada del usuario
 * directo al {@code order by}, y ata el contrato de la API a un conjunto cerrado de campos.</p>
 */
public enum ItemSortField {

    /** Identificador del item ({@code i.id}); es tambien el desempate estable. */
    ITEM_ID("item_id", "i.id"),

    /** Enunciado de la version vigente ({@code v.statement}). */
    STATEMENT("statement", "v.statement"),

    /** Tipo de la version vigente ({@code v.type}). */
    TYPE("type", "v.type"),

    /** Numero de la version vigente ({@code v.versionNumber}). */
    VERSION_NUMBER("version_number", "v.versionNumber"),

    /** Ultima edicion: fecha de creacion de la version vigente ({@code v.createdAt}). */
    UPDATED_AT("updated_at", "v.createdAt");

    /** Nombre del campo tal como lo manda la API en el parametro {@code sort}. */
    private final String apiName;

    /** Expresion JPQL a la que se traduce el campo en el {@code order by} de la consulta. */
    private final String expression;

    ItemSortField(final String apiNameValue, final String expressionValue) {
        this.apiName = apiNameValue;
        this.expression = expressionValue;
    }

    /**
     * La expresion JPQL de este campo, contra los alias {@code i} (item) y {@code v} (version vigente).
     *
     * @return la ruta JPQL para el {@code order by}
     */
    public String getExpression() {
        return expression;
    }

    /**
     * Busca el campo ordenable que corresponde a un nombre de la API.
     *
     * @param apiName nombre del campo recibido en {@code sort}
     * @return el campo permitido, o {@code null} si el nombre no esta en la lista blanca
     */
    public static ItemSortField fromApiName(final String apiName) {
        for (final ItemSortField field : values()) {
            if (field.apiName.equals(apiName)) {
                return field;
            }
        }
        return null;
    }
}
