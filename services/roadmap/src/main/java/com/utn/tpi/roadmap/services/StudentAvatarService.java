package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StudentPetDto;
import com.utn.tpi.roadmap.entities.StudentAvatarEntity;
import com.utn.tpi.roadmap.entities.StudentGlobalAvatarEntity;
import com.utn.tpi.roadmap.repositories.StudentAvatarRepository;
import com.utn.tpi.roadmap.repositories.StudentGlobalAvatarRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Avatar 3D del alumno: uno solo por alumno, global, y compartido por todos
 * sus cursos (#203). La estructura del avatar es opaca para Roadmap: se guarda
 * y se devuelve tal cual, sin validar el catalogo de ids del front.
 *
 * <p>Los endpoints por curso se mantienen por compatibilidad: exigen
 * matricula activa y leen/escriben el mismo avatar global. Mientras el alumno
 * no guarde uno global, las lecturas devuelven su avatar por curso mas reciente
 * para no perder lo que ya estaba guardado; la lectura nunca escribe, y el
 * primer guardado crea el global.</p>
 *
 * <p>Retiro del fallback: no hay migracion de datos, asi que los avatares por
 * curso ({@code student_avatar}) se siguen leyendo hasta que cada alumno que
 * tenga uno haya guardado un avatar global. El fallback (y el
 * {@link StudentAvatarRepository} de este servicio) se puede retirar cuando
 * ya no queden alumnos con avatar por curso y sin global, o despues de una
 * migracion unica que copie el mas reciente por alumno. Antes de eso, retirarlo
 * le haria perder el personaje a quien no volvio a editarlo.</p>
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class StudentAvatarService {

    /** Tipo de la estructura opaca del front. */
    private static final TypeReference<Map<String, Object>> AVATAR = new TypeReference<>() {
    };

    /** Mascota sin seleccion. */
    private static final String PET_NONE = "none";

    /** Mascota pollo. */
    private static final String PET_CHICKEN = "chicken";

    /** Mascota robot. */
    private static final String PET_ROBOT = "robot";

    /** Clave de la mascota en el JSON del front. */
    private static final String KEY_PET = "pet";

    /** Clave de la variante de pollo: el front manda las claves en snake_case. */
    private static final String KEY_CHICKEN_VARIANT = "chicken_variant";

    /** Clave de la variante de robot: el front manda las claves en snake_case. */
    private static final String KEY_ROBOT_VARIANT = "robot_variant";

    /** Avatares globales persistidos. */
    private final StudentGlobalAvatarRepository globalAvatars;

    /** Avatares por curso historicos: solo se leen para migrar el mas reciente. */
    private final StudentAvatarRepository avatars;

    /** Matricula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Serializa y lee la estructura opaca del front. */
    private final ObjectMapper objectMapper;

    /** Transacción del guardado, separada de la consulta a Courses. */
    private final TransactionTemplate transactions;

    /**
     * Avatar global del alumno, si ya lo guardo. Si todavia no hay uno global,
     * devuelve el avatar por curso mas reciente (si existe) sin copiarlo: la
     * lectura no escribe, asi dos cargas simultaneas no chocan con la
     * restriccion unica y una fila dada de baja no se restaura al leer.
     *
     * <p>Limite conocido: si el avatar global estuviera dado de baja,
     * {@code @SQLRestriction} lo oculta y la lectura cae al avatar por curso
     * mas reciente, que puede no ser el ultimo que el alumno guardo. Hoy ningun
     * flujo da de baja el avatar global; si alguno se agrega, hay que decidir
     * si ese caso debe devolver vacio.</p>
     * @param studentId alumno autenticado por el Gateway
     * @return la estructura guardada, o vacio si el alumno nunca guardo un avatar
     */
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> globalAvatarOf(UUID studentId) {
        return globalAvatars.findByStudentId(studentId)
                .map(StudentGlobalAvatarEntity::getAvatar)
                .or(() -> avatars.findFirstByStudentIdOrderByUpdatedAtDesc(studentId)
                        .map(StudentAvatarEntity::getAvatar))
                .map(this::read);
    }

    /**
     * Avatar del alumno en el curso. El avatar es global: este endpoint se
     * mantiene por compatibilidad y exige matricula activa.
     * @param courseCohortId cohorte de la URL
     * @param studentId alumno autenticado por el Gateway
     * @return la estructura guardada, o vacio si todavia no hay avatar
     */
    public Optional<Map<String, Object>> avatarOf(UUID courseCohortId, UUID studentId) {
        enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        return globalAvatarOf(studentId);
    }

    /**
     * Mascota del alumno para el modo arcade (HU74). El avatar es global.
     * @param courseCohortId cohorte de la URL
     * @param studentId alumno autenticado por el Gateway
     * @return mascota y variante/color o null si no eligio
     */
    @Transactional(readOnly = true)
    public StudentPetDto petOf(UUID courseCohortId, UUID studentId) {
        return avatarOf(courseCohortId, studentId)
                .map(this::extractPet)
                .orElseGet(() -> new StudentPetDto(null, null));
    }

    /**
     * Mascota global del alumno para el modo arcade (HU74).
     * @param studentId alumno autenticado por el Gateway
     * @return mascota y variante/color o null si no eligio
     */
    @Transactional(readOnly = true)
    public StudentPetDto petOfGlobal(UUID studentId) {
        return globalAvatarOf(studentId)
                .map(this::extractPet)
                .orElseGet(() -> new StudentPetDto(null, null));
    }

    /**
     * Guarda o reemplaza el avatar global del alumno. Si dos primeros guardados
     * llegan a la vez, el segundo choca con la restriccion unica de
     * {@code student_global_avatar}: se responde 409 {@code avatar.concurrent-save}
     * y el cliente reintenta, esta vez como actualizacion.
     *
     * <p>{@code robot_variant} es un campo del servidor (lo define la skin equipada
     * con {@link #writeRobotVariant}): el que venga del cliente se descarta y se
     * conserva el guardado, o no se escribe la clave si no hay.</p>
     * @param studentId alumno autenticado por el Gateway
     * @param avatar estructura completa del front (reemplazo, no merge)
     * @return la estructura guardada
     */
    @Transactional
    public Map<String, Object> saveGlobal(UUID studentId, Map<String, Object> avatar) {
        StudentGlobalAvatarEntity entity = globalOrNew(studentId);
        Map<String, Object> sanitized = keepStoredRobotVariant(avatar, storedRobotVariant(entity));
        String json = write(sanitized);
        validateSize(json);
        return persist(entity, json);
    }

    /**
     * Variante de robot equipada, tal como está guardada.
     * @param studentId alumno
     * @return la variante, o null si el alumno no tiene avatar o no la definió
     */
    @Transactional(readOnly = true)
    public String robotVariantOf(UUID studentId) {
        return globalAvatarOf(studentId).map(avatar -> asText(avatar.get(KEY_ROBOT_VARIANT))).orElse(null);
    }

    /**
     * Escribe la variante de robot haciendo merge sobre el avatar existente: las
     * demás claves no se tocan. Sin avatar global crea la fila, partiendo del avatar
     * por curso más reciente si lo hay para no esconderlo. Es idempotente.
     * @param studentId alumno
     * @param variant valor de {@code robot_variant}
     */
    @Transactional
    public void writeRobotVariant(UUID studentId, String variant) {
        StudentGlobalAvatarEntity entity = globalOrNew(studentId);
        Map<String, Object> merged = new LinkedHashMap<>(currentOrFallback(entity, studentId));
        if (variant.equals(asText(merged.get(KEY_ROBOT_VARIANT))) && entity.getAvatar() != null) {
            return;
        }
        merged.put(KEY_ROBOT_VARIANT, variant);
        String json = write(merged);
        validateSize(json);
        persist(entity, json);
    }

    private StudentGlobalAvatarEntity globalOrNew(UUID studentId) {
        return activeOrRestoredGlobal(studentId)
                .orElseGet(() -> StudentGlobalAvatarEntity.builder()
                        .studentId(studentId)
                        .build());
    }

    private Map<String, Object> persist(StudentGlobalAvatarEntity entity, String json) {
        entity.replace(json, Instant.now());
        try {
            return read(globalAvatars.saveAndFlush(entity).getAvatar());
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, e, "avatar.concurrent-save");
        }
    }

    private Map<String, Object> currentOrFallback(StudentGlobalAvatarEntity entity, UUID studentId) {
        if (entity.getAvatar() != null) {
            return read(entity.getAvatar());
        }
        return globalAvatarOf(studentId).orElseGet(Map::of);
    }

    private String storedRobotVariant(StudentGlobalAvatarEntity entity) {
        return entity.getAvatar() == null ? null : asText(read(entity.getAvatar()).get(KEY_ROBOT_VARIANT));
    }

    private static Map<String, Object> keepStoredRobotVariant(Map<String, Object> avatar, String storedVariant) {
        Map<String, Object> sanitized = new LinkedHashMap<>(avatar);
        sanitized.remove(KEY_ROBOT_VARIANT);
        if (storedVariant != null) {
            sanitized.put(KEY_ROBOT_VARIANT, storedVariant);
        }
        return sanitized;
    }

    private static String asText(Object value) {
        return value == null ? null : value.toString();
    }

    /**
     * Guarda o reemplaza el avatar del alumno. El avatar es global: este
     * endpoint se mantiene por compatibilidad y exige matricula activa.
     * @param courseCohortId cohorte de la URL
     * @param studentId alumno autenticado por el Gateway
     * @param avatar estructura completa del front (reemplazo, no merge)
     * @return la estructura guardada
     */
    public Map<String, Object> save(UUID courseCohortId, UUID studentId, Map<String, Object> avatar) {
        // Puede hacer fallback HTTP contra Courses: va antes de abrir la transacción.
        enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        return transactions.execute(status -> saveGlobal(studentId, avatar));
    }

    @SuppressWarnings({"PMD.AvoidLiteralsInIfCondition", "PMD.NullAssignment"})
    private StudentPetDto extractPet(Map<String, Object> avatar) {
        if (avatar == null) {
            return new StudentPetDto(null, null);
        }
        Object petObj = avatar.get(KEY_PET);
        if (petObj == null) {
            return new StudentPetDto(null, null);
        }
        String pet = petObj.toString().trim();
        if (pet.isEmpty() || PET_NONE.equalsIgnoreCase(pet)) {
            return new StudentPetDto(null, null);
        }
        String color = extractVariant(pet, avatar);
        return new StudentPetDto(pet.toUpperCase(Locale.ROOT), color);
    }

    private String extractVariant(String pet, Map<String, Object> avatar) {
        if (PET_CHICKEN.equalsIgnoreCase(pet)) {
            return Optional.ofNullable(avatar.get(KEY_CHICKEN_VARIANT)).map(Object::toString).orElse(null);
        }
        if (PET_ROBOT.equalsIgnoreCase(pet)) {
            return Optional.ofNullable(avatar.get(KEY_ROBOT_VARIANT)).map(Object::toString).orElse(null);
        }
        return null;
    }

    /**
     * Avatar global vigente, o el dado de baja ya restaurado: la restriccion
     * unica incluye las filas dadas de baja.
     * @param studentId alumno
     * @return el avatar a reemplazar, o vacio si el alumno nunca guardo uno
     */
    private Optional<StudentGlobalAvatarEntity> activeOrRestoredGlobal(UUID studentId) {
        Optional<StudentGlobalAvatarEntity> active = globalAvatars.findByStudentId(studentId);
        if (active.isPresent() || globalAvatars.restore(studentId) == 0) {
            return active;
        }
        return globalAvatars.findByStudentId(studentId);
    }

    /**
     * Valida el tope de la columna antes de tocar la base.
     * @param json avatar serializado
     */
    private void validateSize(String json) {
        if (json.length() > StudentGlobalAvatarEntity.AVATAR_MAX_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "avatar.too-large",
                    StudentGlobalAvatarEntity.AVATAR_MAX_LENGTH);
        }
    }

    /**
     * Serializa la estructura del front.
     * @param avatar estructura del front
     * @return JSON del avatar
     */
    private String write(Map<String, Object> avatar) {
        try {
            return objectMapper.writeValueAsString(avatar);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("El avatar no se pudo serializar", e);
        }
    }

    /**
     * Lee la estructura guardada.
     * @param json avatar serializado de la fila
     * @return la estructura del front
     */
    private Map<String, Object> read(String json) {
        try {
            return objectMapper.readValue(json, AVATAR);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("El avatar guardado no se pudo leer", e);
        }
    }
}
