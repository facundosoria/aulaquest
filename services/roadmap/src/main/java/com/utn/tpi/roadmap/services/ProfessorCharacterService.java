package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.utn.tpi.roadmap.clients.users.UserProfilesClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ProfessorCharacterDtos.ProfessorCharacterRequest;
import com.utn.tpi.roadmap.dtos.ProfessorCharacterDtos.ProfessorCharacterView;
import com.utn.tpi.roadmap.entities.ProfessorCharacterEntity;
import com.utn.tpi.roadmap.repositories.ProfessorCharacterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Servicio para gestionar el avatar 3D y los diálogos del profesor.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class ProfessorCharacterService {

    /** Tipo de referencia para deserializar mapas de avatar. */
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };
    /** Tipo de referencia para deserializar listas de diálogos. */
    private static final TypeReference<List<String>> LIST_STRING_TYPE = new TypeReference<>() { };

    /** Repositorio de personajes de profesor. */
    private final ProfessorCharacterRepository repository;
    /** Cliente de participantes de cursos. */
    private final CourseParticipantsClient participantsClient;
    /** Cliente de perfiles de usuario. */
    private final UserProfilesClient userProfilesClient;
    /** Serializador JSON. */
    private final ObjectMapper objectMapper;

    /**
     * Guarda o reemplaza el avatar y las frases del profesor autenticado.
     * Utiliza un upsert atómico para soportar concurrencia
     * sin abortar la transacción en PostgreSQL.
     *
     * @param professorId ID del profesor
     * @param request payload con avatar y diálogos
     * @return vista actualizada del personaje
     */
    @Transactional
    public ProfessorCharacterView save(UUID professorId, ProfessorCharacterRequest request) {
        String avatarJson = serialize(request.avatar(), "avatar");
        String dialoguesJson = serialize(request.dialogues(), "dialogues");

        if (avatarJson.length() > ProfessorCharacterEntity.JSON_MAX_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "avatar.too-large", ProfessorCharacterEntity.JSON_MAX_LENGTH);
        }
        if (dialoguesJson.length() > ProfessorCharacterEntity.JSON_MAX_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "dialogues.too-large", ProfessorCharacterEntity.JSON_MAX_LENGTH);
        }

        repository.upsert(professorId, avatarJson, dialoguesJson);

        String name = resolveProfessorName(professorId);
        return new ProfessorCharacterView(professorId, name, request.avatar(), request.dialogues());
    }

    /**
     * Devuelve el personaje del profesor autenticado
     * o uno por defecto si no lo configuró.
     * @param professorId ID del profesor
     * @return vista del personaje
     */
    @Transactional(readOnly = true)
    public ProfessorCharacterView characterOf(UUID professorId) {
        String name = resolveProfessorName(professorId);
        return repository.findByProfessorId(professorId)
                .map(entity -> toView(entity, name))
                .orElseGet(() -> defaultView(professorId, name));
    }

    /**
     * Devuelve la lista de personajes y diálogos de todos los profesores
     * asignados a una cohorte.
     * Si la cohorte no existe o Courses está caído,
     * las excepciones se propagan (404/503).
     * @param courseCohortId cohorte del curso
     * @return lista de personajes
     */
    @Transactional(readOnly = true)
    public List<ProfessorCharacterView> charactersOfCohort(UUID courseCohortId) {
        Set<UUID> professorIds = participantsClient.assignedProfessorIds(courseCohortId);

        if (professorIds == null || professorIds.isEmpty()) {
            return List.of();
        }

        Map<UUID, ProfessorCharacterEntity> charactersByProf = new HashMap<>();
        for (ProfessorCharacterEntity entity : repository.findByProfessorIdIn(professorIds)) {
            charactersByProf.put(entity.getProfessorId(), entity);
        }

        Map<UUID, UserProfile> profiles = userProfilesClient.profilesOf(new ArrayList<>(professorIds));

        List<ProfessorCharacterView> result = new ArrayList<>();
        for (UUID profId : professorIds) {
            String name = formatProfessorName(profiles.get(profId));
            ProfessorCharacterEntity entity = charactersByProf.get(profId);
            if (entity != null) {
                result.add(toView(entity, name));
            } else {
                result.add(defaultView(profId, name));
            }
        }
        return result;
    }

    private ProfessorCharacterView toView(ProfessorCharacterEntity entity, String professorName) {
        Map<String, Object> avatar = deserialize(entity.getAvatar(), MAP_TYPE);
        List<String> dialogues = deserialize(entity.getDialogues(), LIST_STRING_TYPE);
        return new ProfessorCharacterView(entity.getProfessorId(), professorName, avatar, dialogues != null ? dialogues : List.of());
    }

    private ProfessorCharacterView defaultView(UUID professorId, String professorName) {
        return new ProfessorCharacterView(professorId, professorName, null, List.of());
    }

    private String resolveProfessorName(UUID professorId) {
        try {
            return userProfilesClient.profileOf(professorId)
                    .map(this::formatProfessorName)
                    .orElse("");
        } catch (Exception e) {
            log.warn("No se pudo obtener el perfil del profesor {}: {}", professorId, e.getMessage());
            return "";
        }
    }

    private String formatProfessorName(UserProfile profile) {
        if (profile == null) {
            return "";
        }
        String first = profile.firstNames() != null ? profile.firstNames().trim() : "";
        String last = profile.lastNames() != null ? profile.lastNames().trim() : "";
        return (first + " " + last).trim();
    }

    private String serialize(Object obj, String field) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e, "character.invalid-json", field);
        }
    }

    private <T> T deserialize(String json, TypeReference<T> typeRef) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, typeRef);
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize professor character JSON: {}", e.getMessage());
            return null;
        }
    }
}
