package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Contratos de entrada y salida del personaje y diálogos del profesor.
 */
@SuppressWarnings({"PMD.MissingStaticMethodInNonInstantiatableClass", "PMD.CommentSize"})
public final class ProfessorCharacterDtos {

    /** Máximo de frases de diálogo permitidas por profesor. */
    public static final int MAX_DIALOGUES = 3;

    /** Máxima longitud en caracteres por frase de diálogo. */
    public static final int MAX_DIALOGUE_LENGTH = 200;

    private ProfessorCharacterDtos() {
    }

    /**
     * Vista del personaje del profesor.
     * @param professorId ID del profesor
     * @param professorName nombre real del profesor para mostrar en el diálogo
     * @param avatar estructura opaca del avatar modular 3D, o null si usa el default
     * @param dialogues frases que dice al azar (hasta 3)
     */
    public record ProfessorCharacterView(
            @JsonProperty("professor_id") UUID professorId,
            @JsonProperty("professor_name") String professorName,
            @JsonProperty("avatar") Map<String, Object> avatar,
            @JsonProperty("dialogues") List<String> dialogues) {
    }

    /**
     * Cuerpo para guardar o reemplazar el personaje y diálogos del profesor.
     * @param avatar configuración completa del avatar modular
     * @param dialogues hasta 3 frases de diálogo
     *        (hasta 200 caracteres cada una, no vacías)
     */
    public record ProfessorCharacterRequest(
            @NotNull @JsonProperty("avatar") Map<String, Object> avatar,
            @NotNull @Size(max = MAX_DIALOGUES) @JsonProperty("dialogues")
            List<@NotBlank @Size(max = MAX_DIALOGUE_LENGTH) String> dialogues) {
    }
}
