package com.utn.tpi.roadmap.clients.courses;

/**
 * Estado de publicación de un material de Courses visto por un consumidor de
 * servicio (HU-42, P-11.6): {@code PUBLISHED}, {@code DRAFT} o
 * {@code NOT_AVAILABLE} (despublicado o dado de baja).
 */
public enum MaterialPublicationStatus {

    /** Publicado: se puede abrir. */
    PUBLISHED,

    /** Borrador: existe pero no se expone la URL. */
    DRAFT,

    /** Despublicado o dado de baja: no hay recurso que abrir. */
    NOT_AVAILABLE;

    /**
     * Interpreta el estado que viaja en el wire. Un valor ausente o
     * desconocido se degrada a {@code NOT_AVAILABLE}: nunca se asume
     * publicado sin dato, para no exponer un recurso que Courses no confirmó.
     * @param value texto devuelto por Courses, o null
     * @return el estado; nunca null
     */
    public static MaterialPublicationStatus fromWire(String value) {
        if (value == null) {
            return NOT_AVAILABLE;
        }
        String normalized = value.trim();
        for (MaterialPublicationStatus status : values()) {
            if (status.name().equalsIgnoreCase(normalized)) {
                return status;
            }
        }
        return NOT_AVAILABLE;
    }
}
