package com.utn.tpi.roadmap.services.rulecache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.graph.sync.GraphStructureChanged;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Fotos de las reglas por roadmap (HT-18, T-18.4). Se tira la de un roadmap
 * cuando se confirma una edición de su estructura (GraphStructureChanged).
 */
@Component
public class RoadmapRuleCache {

    // Sólo se usa en transacciones de solo lectura: dentro de una edición o
    // del consumo de un evento hay que ver los cambios sin confirmar, que la
    // foto no tiene. Caffeine bloquea por clave mientras carga, así que una
    // invalidación que llega durante la carga tira esa foto al terminar.

    /** Entradas del índice por cada roadmap que entra en la caché. */
    private static final long OWNERS_PER_ROADMAP = 200L;

    /** Arma las fotos. */
    private final RoadmapRulesLoader loader;

    /** Transaction-scoped projected rules; Postgres cache remains the fallback. */
    private final Neo4jRuleSnapshots projected;

    /** TTL y tamaño. */
    private final RuleCacheProperties properties;

    /** Si la transacción en curso es de solo lectura. */
    private final BooleanSupplier readOnlyTransaction;

    /** Foto por roadmap. */
    private final Cache<UUID, RoadmapRules> byRoadmap;

    /** Roadmap de cada nodo o unidad: no cambia nunca, así que no se invalida. */
    private final Cache<UUID, UUID> roadmapOfOwner;

    /**
     * Caché con el reloj del sistema y la transacción de Spring.
     *
     * @param rulesLoader arma las fotos
     * @param cacheProperties flag, TTL y tamaño
     * @param graphRules projected readonly rules, with guarded Postgres fallback
     */
    @Autowired
    public RoadmapRuleCache(RoadmapRulesLoader rulesLoader, RuleCacheProperties cacheProperties,
                            Neo4jRuleSnapshots graphRules) {
        this(rulesLoader, cacheProperties, Ticker.systemTicker(),
                TransactionSynchronizationManager::isCurrentTransactionReadOnly, graphRules);
    }

    /**
     * Caché con reloj y transacción propios, para los tests.
     *
     * @param rulesLoader arma las fotos
     * @param cacheProperties flag, TTL y tamaño
     * @param ticker reloj de los vencimientos
     * @param readOnly si la transacción en curso es de solo lectura
     */
    RoadmapRuleCache(RoadmapRulesLoader rulesLoader, RuleCacheProperties cacheProperties, Ticker ticker,
                     BooleanSupplier readOnly) {
        this(rulesLoader, cacheProperties, ticker, readOnly, null);
    }

    RoadmapRuleCache(RoadmapRulesLoader rulesLoader, RuleCacheProperties cacheProperties, Ticker ticker,
                     BooleanSupplier readOnly, Neo4jRuleSnapshots graphRules) {
        this.loader = rulesLoader;
        this.projected = graphRules;
        this.properties = cacheProperties;
        this.readOnlyTransaction = readOnly;
        this.byRoadmap = Caffeine.newBuilder().ticker(ticker).expireAfterWrite(cacheProperties.ttl())
                .maximumSize(cacheProperties.maxRoadmaps()).build();
        this.roadmapOfOwner = Caffeine.newBuilder().ticker(ticker).expireAfterWrite(cacheProperties.ttl())
                .maximumSize(cacheProperties.maxRoadmaps() * OWNERS_PER_ROADMAP).build();
    }

    /**
     * Foto del roadmap de un nodo o una unidad.
     *
     * @param ownerId nodo o unidad
     * @return la foto, o vacía si no aplica la caché o la pieza no existe
     */
    public Optional<RoadmapRules> rulesOwning(UUID ownerId) {
        if (!readOnlyTransaction.getAsBoolean()) {
            return Optional.empty();
        }
        if (projected != null) {
            Optional<RoadmapRules> graphRules = projected.rulesOwning(ownerId);
            if (graphRules.isPresent()) {
                return graphRules;
            }
        }
        UUID roadmapId = roadmapOfOwner.get(ownerId, loader::roadmapOf);
        return roadmapId == null ? Optional.empty() : Optional.ofNullable(byRoadmap.get(roadmapId, this::load));
    }

    /**
     * Tira las fotos de los roadmaps cuya estructura cambió y ya se confirmó.
     *
     * @param changed roadmaps cambiados en un commit
     */
    @EventListener
    public void onStructureChanged(GraphStructureChanged changed) {
        byRoadmap.invalidateAll(changed.roadmapIds());
    }

    private RoadmapRules load(UUID roadmapId) {
        RoadmapRules rules = loader.load(roadmapId);
        rules.ownerIds().forEach(ownerId -> roadmapOfOwner.put(ownerId, roadmapId));
        return rules;
    }
}
