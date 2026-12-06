package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

/**
 * Contratos de entrada y salida del avatar 3D global del alumno (#203).
 * El `avatar` es una estructura opaca del front: Roadmap la persiste y la
 * devuelve tal cual, sin validar el catálogo de ids.
 */
public interface StudentAvatarDtos {

    /**
     * Vista del avatar de un alumno en un curso.
     * @param avatar estructura del front, o null si todavía no guardó una
     */
    record StudentAvatarView(@JsonProperty("avatar") Map<String, Object> avatar) {
    }

    /**
     * Cuerpo para guardar el avatar.
     * @param avatar estructura del front completa (reemplazo, no merge)
     */
    record StudentAvatarRequest(@NotNull @JsonProperty("avatar") Map<String, Object> avatar) {
    }
}
