package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Respaldo en memoria para la vista de staff ante fallas de base de datos.
 * Se pierde al reiniciar el microservicio (T-45.7).
 */
@Component
public class RankingFallbackCache {

    /** Reloj para marcar generated_at. */
    private final Clock clock;
    /** Caché en memoria para vistas de staff. */
    private final Cache<StaffRankingKey, StaffRankingView> staffCache;

    /**
     * Crea la caché con el reloj del sistema.
     * @param properties configuración de TTL y tamaño
     */
    @Autowired
    public RankingFallbackCache(RankingFallbackCacheProperties properties) {
        this(properties, Clock.systemUTC(), Ticker.systemTicker());
    }

    /**
     * Constructor para pruebas con reloj y ticker configurables.
     * @param properties configuración de TTL y tamaño
     * @param systemClock reloj para marcar generated_at
     * @param ticker ticker de Caffeine para expiración
     */
    public RankingFallbackCache(RankingFallbackCacheProperties properties,
                                Clock systemClock,
                                Ticker ticker) {
        this.clock = systemClock;
        this.staffCache = Caffeine.newBuilder()
                .expireAfterWrite(properties.ttl())
                .maximumSize(properties.maxSize())
                .ticker(ticker)
                .build();
    }

    /**
     * Obtiene la última vista de staff si está en caché.
     * @param courseCohortId cohorte consultada
     * @return vista previa o vacío si no hay o expiró
     */
    public Optional<StaffRankingView> getStaff(UUID courseCohortId) {
        return getStaff(XpScope.ofCourse(courseCohortId), null);
    }

    /**
     * Obtiene la última vista de staff del ámbito si está en caché (T-17.3).
     * @param scope ámbito consultado: el curso o un roadmap propio
     * @return vista previa o vacío si no hay o expiró
     */
    public Optional<StaffRankingView> getStaff(XpScope scope) {
        return getStaff(scope, null);
    }

    /**
     * Obtiene la última vista de staff del curso para una comisión (T-45.8).
     * @param courseCohortId cohorte consultada
     * @param groupId comisión consultada o null para el curso
     * @return vista previa o vacío si no hay o expiró
     */
    public Optional<StaffRankingView> getStaff(UUID courseCohortId, UUID groupId) {
        return getStaff(XpScope.ofCourse(courseCohortId), groupId);
    }

    /**
     * Obtiene la última vista de staff del ámbito y la comisión si está en caché.
     * @param scope ámbito consultado: el curso o un roadmap propio (T-17.3)
     * @param groupId comisión consultada o null para todo el ámbito (T-45.8)
     * @return vista previa o vacío si no hay o expiró
     */
    public Optional<StaffRankingView> getStaff(XpScope scope, UUID groupId) {
        return Optional.ofNullable(staffCache.getIfPresent(new StaffRankingKey(scope, groupId)));
    }

    /**
     * Guarda la última vista de staff exitosa.
     * @param courseCohortId cohorte consultada
     * @param view vista generada
     */
    public void putStaff(UUID courseCohortId, StaffRankingView view) {
        putStaff(XpScope.ofCourse(courseCohortId), null, view);
    }

    /**
     * Guarda la última vista de staff exitosa del ámbito (T-17.3).
     * @param scope ámbito consultado: el curso o un roadmap propio
     * @param view vista generada
     */
    public void putStaff(XpScope scope, StaffRankingView view) {
        putStaff(scope, null, view);
    }

    /**
     * Guarda la última vista de staff exitosa del curso para una comisión (T-45.8).
     * @param courseCohortId cohorte consultada
     * @param groupId comisión consultada o null para el curso
     * @param view vista generada
     */
    public void putStaff(UUID courseCohortId, UUID groupId, StaffRankingView view) {
        putStaff(XpScope.ofCourse(courseCohortId), groupId, view);
    }

    /**
     * Guarda la última vista de staff exitosa del ámbito y la comisión.
     * @param scope ámbito consultado: el curso o un roadmap propio (T-17.3)
     * @param groupId comisión consultada o null para todo el ámbito (T-45.8)
     * @param view vista generada
     */
    public void putStaff(XpScope scope, UUID groupId, StaffRankingView view) {
        staffCache.put(new StaffRankingKey(scope, groupId), view);
    }

    /**
     * Instante actual según el reloj configurado.
     * @return instante para sellar generated_at
     */
    public Instant now() {
        return Instant.now(clock);
    }

    /**
     * Invalida todos los ámbitos de la cohorte después de confirmar la transacción.
     * @param event cambio confirmado en los ajustes
     */
    @TransactionalEventListener
    void onSettingsChanged(CourseRankingSettingsService.SettingsChanged event) {
        staffCache.asMap().keySet().removeIf(key -> key.scope().courseCohortId().equals(event.courseCohortId()));
    }

    private record StaffRankingKey(XpScope scope, UUID groupId) {
    }
}
