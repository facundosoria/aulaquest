package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseParametersClient;
import com.utn.tpi.roadmap.clients.courses.CourseParametersProperties;
import com.utn.tpi.roadmap.clients.courses.CourseParametersUnavailableException;
import com.utn.tpi.roadmap.clients.courses.EffectiveCourseParameters;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Resuelve parámetros efectivos de una cohorte con precedencia cohorte > global.
 * <p>Courses resuelve los overrides; si no responde, Roadmap usa los defaults
 * globales de Backoffice. La caché evita pegarle a Courses en cada nivel o ranking.</p>
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
public class EffectiveCourseParameterService {

    /** Cliente de Courses, o null en modo stub. */
    private final CourseParametersClient courseParameters;

    /** Defaults globales de Backoffice. */
    private final ParCatalogClient globalParameters;

    /** Caché por organización y cohorte: un valor nunca cruza organizaciones. */
    private final Cache<CohortKey, EffectiveCourseParameters> cache;

    /**
     * Crea el servicio.
     * @param courseClient cliente de Courses, o null en modo stub
     * @param globalClient parámetros globales de Backoffice
     * @param properties configuración de caché del cliente
     */
    @Autowired
    public EffectiveCourseParameterService(@Autowired(required = false) CourseParametersClient courseClient,
                                           ParCatalogClient globalClient,
                                           CourseParametersProperties properties) {
        this.courseParameters = courseClient;
        this.globalParameters = globalClient;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(properties.cacheTtl())
                .maximumSize(properties.cacheSize())
                .build();
    }

    /**
     * Parámetros efectivos de la cohorte.
     * @param courseCohortId cohorte
     * @return valores efectivos; si Courses falla, defaults globales
     */
    public EffectiveCourseParameters forCourse(UUID courseCohortId) {
        CohortKey key = new CohortKey(OrganizationContext.requireCurrent(), courseCohortId);
        EffectiveCourseParameters cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        EffectiveCourseParameters resolved = readCourse(courseCohortId);
        cache.put(key, resolved);
        return resolved;
    }

    /**
     * Parámetros efectivos para mostrarlos, tolerando que falte la curva PAR-09. Si la curva global
     * no está disponible pero las dificultades sí, devuelve la respuesta parcial con la curva vacía
     * en lugar de fallar. Si tampoco hay dificultades, Backoffice no responde y se propaga el error.
     * La respuesta parcial no se cachea: quienes necesitan la curva (niveles, ranking, insignias)
     * siguen usando {@link #forCourse(UUID)}, que falla si falta.
     * @param courseCohortId cohorte
     * @return valores efectivos, con la curva vacía si PAR-09 no está disponible
     */
    public EffectiveCourseParameters forCourseLenient(UUID courseCohortId) {
        try {
            return forCourse(courseCohortId);
        } catch (ParUnavailableException curveUnavailable) {
            Optional<Map<String, Integer>> difficultyOptions = globalDifficultyOptions(courseCohortId);
            if (difficultyOptions.isEmpty()) {
                throw curveUnavailable;
            }
            log.warn("Curva PAR-09 no disponible para la cohorte {}: {}",
                    courseCohortId, curveUnavailable.getDetailMessageCode());
            return new EffectiveCourseParameters(courseCohortId, difficultyOptions.get(), List.of(), null, null,
                    true);
        }
    }

    /**
     * Curva de niveles efectiva.
     * @param courseCohortId cohorte
     * @return curva PAR-09 de la cohorte o global
     */
    public List<ParLevel> levelCurve(UUID courseCohortId) {
        return forCourse(courseCohortId).levelCurve();
    }

    /**
     * XP por dificultad efectivo.
     * @param courseCohortId cohorte
     * @return mapa de claves PAR-01 a XP; vacío si PAR-01 no está disponible
     */
    public Map<String, Integer> difficultyOptions(UUID courseCohortId) {
        return forCourse(courseCohortId).difficultyOptions();
    }

    /**
     * Tope de reintentos efectivo.
     * @param courseCohortId cohorte
     * @return PAR-13, o null si no se pudo leer
     */
    public Integer maxRetries(UUID courseCohortId) {
        return forCourse(courseCohortId).maxRetries();
    }

    /**
     * Tope de reintentos para acotar el override del nodo. Una caída de los parámetros
     * no bloquea: sin techo, el override viaja sin acotar (gate y mapa, #438).
     * @param courseCohortId cohorte
     * @return PAR-13, o null si no se pudo leer
     */
    public Integer maxRetriesOrNull(UUID courseCohortId) {
        try {
            return maxRetries(courseCohortId);
        } catch (ParUnavailableException | CourseParametersUnavailableException unavailable) {
            log.warn("Sin PAR-13 para la cohorte {}: {}", courseCohortId, unavailable.getDetailMessageCode());
            return null;
        }
    }

    /**
     * Tiempo de resolución efectivo en horas.
     * @param courseCohortId cohorte
     * @return PAR-20, o null si no se pudo leer
     */
    public Integer resolutionTimeHours(UUID courseCohortId) {
        return forCourse(courseCohortId).resolutionTimeHours();
    }

    /**
     * Indica si una clave de dificultad existe en el PAR-01 efectivo.
     * @param courseCohortId cohorte
     * @param difficulty clave consultada
     * @return true si existe
     */
    public boolean hasDifficulty(UUID courseCohortId, String difficulty) {
        return difficulty != null && difficultyOptions(courseCohortId).containsKey(difficulty);
    }

    /**
     * Indica si el catálogo PAR-01 se pudo resolver. Un {@code false} significa que
     * Courses y Backoffice no respondieron, no que la clave pedida no exista.
     * @param courseCohortId cohorte
     * @return true si el catálogo de dificultades está disponible
     */
    public boolean isDifficultyCatalogAvailable(UUID courseCohortId) {
        return forCourse(courseCohortId).difficultyCatalogAvailable();
    }

    /**
     * Clave de caché de los parámetros efectivos.
     * @param organizationId organización del contexto
     * @param courseCohortId cohorte
     */
    private record CohortKey(UUID organizationId, UUID courseCohortId) {
    }

    private EffectiveCourseParameters readCourse(UUID courseCohortId) {
        if (courseParameters != null) {
            try {
                return courseParameters.forCourse(courseCohortId);
            } catch (CourseParametersUnavailableException | ParUnavailableException e) {
                log.warn("Parámetros de la cohorte {} no disponibles, se usan los globales: {}",
                        courseCohortId, e.getDetailMessageCode());
            }
        }
        return globalFallback(courseCohortId);
    }

    private EffectiveCourseParameters globalFallback(UUID courseCohortId) {
        // Cada parámetro global se resuelve por separado: la curva PAR-09 no puede
        // quedar inutilizable porque PAR-01 falte o sea inválido (niveles, ranking
        // e insignias no necesitan XP por dificultad).
        Optional<Map<String, Integer>> difficultyOptions = globalDifficultyOptions(courseCohortId);
        return new EffectiveCourseParameters(courseCohortId,
                difficultyOptions.orElseGet(Map::of), globalParameters.levelCurve(), null, null,
                difficultyOptions.isPresent());
    }

    private Optional<Map<String, Integer>> globalDifficultyOptions(UUID courseCohortId) {
        try {
            return Optional.ofNullable(globalParameters.difficultyXp());
        } catch (ParUnavailableException unavailable) {
            log.warn("PAR-01 global no disponible para la cohorte {}: {}",
                    courseCohortId, unavailable.getDetailMessageCode());
            // empty = catálogo desconocido (no un catálogo vacío): las claves custom
            // no se pueden validar y el llamante debe fallar con 503, no con 400.
            return Optional.empty();
        }
    }
}
