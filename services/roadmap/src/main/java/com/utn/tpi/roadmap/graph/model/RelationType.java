package com.utn.tpi.roadmap.graph.model;

import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Arrays;
import java.util.List;

/**
 * Catálogo cerrado de tipos de relación entre nodos o secciones (DEC-018).
 */
@Schema(description = "Tipo de relación del catálogo; solo requires afecta el desbloqueo")
public enum RelationType {

    // El profesor no crea tipos nuevos: un valor fuera de esta lista se
    // rechaza (fromValue, y con 400 en T-18.7). Los textos visibles («Requiere»,
    // «Relacionado con») los traduce el front a partir del valor de la API; un
    // nombre propio de la arista viaja en GraphEdge.label.

    /** Prerrequisito: el destino no se desbloquea sin cumplir el origen. */
    REQUIRES("requires", true),

    /** Sugerencia: conviene hacer el origen antes, pero no bloquea. */
    RECOMMENDS("recommends", false),

    /** Informativa: el origen pertenece al destino. */
    BELONGS_TO("belongs_to", false),

    /** Informativa: los dos temas están relacionados. */
    RELATED_TO("related_to", false),

    /** Informativa: el origen es parte del destino. */
    PART_OF("part_of", false);

    /** Valor en el JSON de la API, en snake_case como el resto del micro. */
    private final String wireValue;

    /** Si la relación cambia lo que el alumno necesita para desbloquear. */
    private final boolean unlocking;

    RelationType(String serializedValue, boolean blocksUnlock) {
        wireValue = serializedValue;
        unlocking = blocksUnlock;
    }

    /** @return el valor que viaja en el JSON, por ejemplo {@code belongs_to} */
    @JsonValue
    public String value() {
        return wireValue;
    }

    /**
     * Solo REQUIRES afecta el desbloqueo (HU-65 CA4).
     *
     * @return true si el tipo cambia lo que exige el destino
     */
    public boolean affectsUnlock() {
        return unlocking;
    }

    // REQUIRES no es una relación propia en Neo4j: vive en el árbol de reglas
    // (UNLOCKED_BY + HAS_OPERAND, decisión D1 de T-16.4). Los demás se guardan
    // como una relación con el mismo nombre que la constante del enum.

    /**
     * Si el tipo se guarda como relación propia, con el nombre de la constante.
     *
     * @return false solo para REQUIRES, que vive en el árbol de reglas
     */
    public boolean storedAsRelationship() {
        return !unlocking;
    }

    /**
     * Tipo del catálogo para un valor de la API.
     *
     * @param value valor recibido, por ejemplo {@code related_to}
     * @return el tipo correspondiente
     * @throws IllegalArgumentException si el valor no está en el catálogo
     */
    public static RelationType fromValue(String value) {
        return Arrays.stream(values())
                .filter(type -> type.wireValue.equals(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Tipo de relación fuera del catálogo: " + value));
    }

    /** @return los cuatro tipos que no bloquean, en el orden del catálogo */
    public static List<RelationType> informative() {
        return Arrays.stream(values()).filter(type -> !type.unlocking).toList();
    }
}
