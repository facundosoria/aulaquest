package com.utn.tpi.roadmap.layout;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.UUID;

/**
 * Claves canónicas y serialización del layout.
 */
@SuppressWarnings("PMD.CommentSize")
public final class LayoutKeys {

    /** Tipo de extremo correspondiente a un nodo. */
    private static final String NODE = "node";

    private LayoutKeys() {
    }

    /**
     * Construye la clave canónica de una relación de prerrequisito.
     * @param sourceType tipo de origen
     * @param sourceId origen
     * @param targetType tipo de destino
     * @param targetId destino
     * @return clave canónica
     */
    public static String requires(String sourceType, UUID sourceId, String targetType, UUID targetId) {
        String base = "REQUIRES:" + sourceId + "->" + targetId;
        return NODE.equals(sourceType) && NODE.equals(targetType)
                ? base : base + ":" + sourceType + "->" + targetType;
    }

    /**
     * Construye la clave canónica de una relación tipada.
     * @param kind nombre del tipo de relación
     * @param relationId id de la relación
     * @return clave canónica
     */
    public static String relation(String kind, UUID relationId) {
        return kind + ":" + relationId;
    }

    /**
     * Deserializa un documento persistido.
     * @param json serializador configurado
     * @param document texto JSON
     * @return documento deserializado
     */
    public static LayoutDocument decode(ObjectMapper json, String document) {
        try {
            return json.readValue(document, LayoutDocument.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Documento de layout persistido inválido", ex);
        }
    }

    /**
     * Serializa un documento a JSON.
     * @param json serializador configurado
     * @param document documento visual
     * @return texto JSON
     */
    public static String encode(ObjectMapper json, LayoutDocument document) {
        try {
            return json.writeValueAsString(document);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("No se pudo serializar el layout", ex);
        }
    }
}
