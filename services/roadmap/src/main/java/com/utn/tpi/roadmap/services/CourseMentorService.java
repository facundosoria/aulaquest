package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CourseMentorDtos.CourseMentorView;
import com.utn.tpi.roadmap.entities.CourseMentorEntity;
import com.utn.tpi.roadmap.repositories.CourseMentorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Personaje guía del curso (HU-69, T-69.2): el nombre y el aspecto que eligió el profesor
 * para Hernán. El aspecto es opaco para Roadmap, como el avatar del alumno: se guarda
 * y se devuelve tal cual. Los permisos (dueño del curso o staff) los controla el controlador.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseMentorService {

    /** Tipo de la estructura opaca del front. */
    private static final TypeReference<Map<String, Object>> LOOK = new TypeReference<>() {
    };

    /** Personajes persistidos. */
    private final CourseMentorRepository mentors;

    /** Serializa y lee la estructura opaca del front. */
    private final ObjectMapper objectMapper;

    /**
     * Personaje guía del curso; todo por defecto si el profesor no lo configuró.
     * @param courseCohortId cohorte de la URL
     * @return nombre y aspecto, con null donde va el valor por defecto
     */
    @Transactional(readOnly = true)
    public CourseMentorView mentorOf(UUID courseCohortId) {
        return mentors.findByCourseCohortId(courseCohortId).map(this::view).orElse(CourseMentorView.DEFAULT);
    }

    /**
     * Guarda o reemplaza el personaje guía del curso. Nombre en blanco o null vuelve a
     * «Hernán»; aspecto null vuelve al de por defecto.
     * @param courseCohortId cohorte de la URL
     * @param name nombre elegido, o null
     * @param look aspecto elegido, o null
     * @param editedBy quien lo guarda
     * @return el personaje guardado
     */
    @Transactional
    public CourseMentorView save(UUID courseCohortId, String name, Map<String, Object> look, UUID editedBy) {
        String cleanName = name == null || name.isBlank() ? null : name.strip();
        if (cleanName != null && cleanName.length() > CourseMentorEntity.NAME_MAX_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "mentor.name-too-long",
                    CourseMentorEntity.NAME_MAX_LENGTH);
        }
        String lookJson = look == null ? null : write(look);
        if (lookJson != null && lookJson.length() > CourseMentorEntity.LOOK_MAX_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "mentor.look-too-large",
                    CourseMentorEntity.LOOK_MAX_LENGTH);
        }
        CourseMentorEntity entity = activeOrRestored(courseCohortId)
                .orElseGet(() -> CourseMentorEntity.builder().courseCohortId(courseCohortId).build());
        entity.replace(cleanName, lookJson, editedBy, Instant.now());
        return view(mentors.save(entity));
    }

    /**
     * Personaje vigente del curso, o el dado de baja ya restaurado: la restricción única
     * incluye las filas dadas de baja.
     * @param courseCohortId cohorte de la URL
     * @return el personaje a reemplazar, o vacío si el curso nunca tuvo uno
     */
    private Optional<CourseMentorEntity> activeOrRestored(UUID courseCohortId) {
        Optional<CourseMentorEntity> active = mentors.findByCourseCohortId(courseCohortId);
        if (active.isPresent() || mentors.restore(courseCohortId) == 0) {
            return active;
        }
        return mentors.findByCourseCohortId(courseCohortId);
    }

    private CourseMentorView view(CourseMentorEntity entity) {
        return new CourseMentorView(entity.getName(), entity.getLook() == null ? null : read(entity.getLook()));
    }

    private String write(Map<String, Object> look) {
        try {
            return objectMapper.writeValueAsString(look);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("El aspecto no se pudo serializar", e);
        }
    }

    private Map<String, Object> read(String json) {
        try {
            return objectMapper.readValue(json, LOOK);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("El aspecto guardado no se pudo leer", e);
        }
    }
}
