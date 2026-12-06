package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Optional;
import java.util.UUID;

/**
 * Caché de vida corta de la vista completa del profesor para los pedidos
 * paginados: cada página y cada búsqueda recortan la misma vista en lugar de
 * rearmarla. Solo guarda vistas FRESH, así que nunca reemplaza al respaldo
 * ante caídas ({@link RankingFallbackCache}) ni retiene datos degradados.
 */
@Component
public class RankingPageCache {

    /** Falso cuando el TTL es cero: no se guarda ni se lee nada. */
    private final boolean enabled;

    /** Vistas completas por ámbito y comisión. */
    private final Cache<Key, StaffRankingView> views;

    /**
     * Crea la caché con el ticker del sistema.
     * @param properties TTL y tamaño
     */
    @Autowired
    public RankingPageCache(RankingPageCacheProperties properties) {
        this(properties, Ticker.systemTicker());
    }

    /**
     * Constructor para pruebas con ticker configurable.
     * @param properties TTL y tamaño
     * @param ticker ticker de Caffeine para la expiración
     */
    public RankingPageCache(RankingPageCacheProperties properties, Ticker ticker) {
        this.enabled = properties.enabled();
        this.views = Caffeine.newBuilder()
                .expireAfterWrite(properties.ttl())
                .maximumSize(properties.maxSize())
                .ticker(ticker)
                .build();
    }

    /**
     * Vista completa reciente del ámbito y la comisión.
     * @param scope ámbito consultado: el curso o un roadmap propio
     * @param groupId comisión efectiva o null para todo el ámbito
     * @return la vista, o vacío si no hay, expiró o la caché está apagada
     */
    public Optional<StaffRankingView> get(XpScope scope, UUID groupId) {
        return enabled ? Optional.ofNullable(views.getIfPresent(new Key(scope, groupId))) : Optional.empty();
    }

    /**
     * Guarda la vista completa si es FRESH. Una DEGRADED o STALE no se guarda:
     * el siguiente pedido vuelve a intentar con los datos completos.
     * @param scope ámbito consultado: el curso o un roadmap propio
     * @param groupId comisión efectiva o null para todo el ámbito
     * @param view vista completa recién armada
     */
    public void put(XpScope scope, UUID groupId, StaffRankingView view) {
        if (enabled && view.dataStatus() == RankingDataStatus.FRESH) {
            views.put(new Key(scope, groupId), view);
        }
    }

    /**
     * Descarta las vistas de la cohorte al confirmar sus nuevos ajustes.
     * @param event actualización confirmada
     */
    @TransactionalEventListener
    void onSettingsChanged(CourseRankingSettingsService.SettingsChanged event) {
        views.asMap().keySet().removeIf(key -> key.scope().courseCohortId().equals(event.courseCohortId()));
    }

    private record Key(XpScope scope, UUID groupId) {
    }
}
