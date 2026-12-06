package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.entities.CourseMentorEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Contratos del personaje guía del curso (HU-69, T-69.2). El `look` es una estructura
 * opaca del front, como el avatar del alumno: Roadmap la guarda y la devuelve tal cual.
 */
@SuppressWarnings("PMD.CommentSize")
public interface CourseMentorDtos {

    /**
     * Personaje guía del curso. Null en un campo = el valor por defecto del front.
     * @param name nombre elegido por el profesor, o null («Hernán»)
     * @param look aspecto elegido, o null (el de por defecto)
     */
    record CourseMentorView(
            @Schema(description = "Nombre elegido por el profesor; null = Hernán", nullable = true,
                    example = "Hernán")
            @JsonProperty("name") String name,
            @Schema(description = "Aspecto elegido (estructura del front); null = el de por defecto",
                    nullable = true)
            @JsonProperty("look") Map<String, Object> look) {

        /** Curso sin personaje configurado: todo por defecto. */
        public static final CourseMentorView DEFAULT = new CourseMentorView(null, null);
    }

    /**
     * Cuerpo para guardar el personaje guía (reemplazo completo, no merge).
     * @param name nombre; null o en blanco vuelve a «Hernán»
     * @param look aspecto; null vuelve al de por defecto
     */
    record CourseMentorRequest(
            @Size(max = CourseMentorEntity.NAME_MAX_LENGTH) @JsonProperty("name") String name,
            @JsonProperty("look") Map<String, Object> look) {
    }
}
