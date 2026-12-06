package com.utn.tpi.roadmap.graph.testing;

/**
 * Cuerpos del editor para probar el esquema cerrado (HT-18, T-18.7, DEC-018):
 * uno válido por cada pedido y un helper que le suma un campo.
 */
public final class ClosedSchemaFixtures {

    /** Alta o edición completa de un nodo de lectura. */
    public static final String NODE_REQUEST = "{\"type\":\"CONTENT\",\"name\":\"Variables\",\"sort_order\":1,"
            + "\"mandatory\":true,\"lives_policy\":\"STANDARD\"}";

    /** Edición parcial de un nodo con sólo lo personalizable. */
    public static final String NODE_PATCH = "{\"name\":\"Variables y tipos\",\"description\":\"Primer contacto\"}";

    /** Alta o edición completa de una unidad. */
    public static final String SECTION_REQUEST = "{\"name\":\"Fundamentos\",\"sort_order\":1}";

    /** Edición parcial de una unidad. */
    public static final String SECTION_PATCH = "{\"name\":\"Fundamentos de Java\"}";

    private ClosedSchemaFixtures() {
    }

    /**
     * Copia del cuerpo con un campo más al final.
     * @param json objeto JSON válido
     * @param field nombre del campo
     * @param rawValue valor ya escrito en JSON, por ejemplo {@code "\"rojo\""}
     * @return el cuerpo con el campo sumado
     */
    public static String withField(String json, String field, String rawValue) {
        int end = json.lastIndexOf('}');
        return json.substring(0, end) + ",\"" + field + "\":" + rawValue + "}";
    }
}
