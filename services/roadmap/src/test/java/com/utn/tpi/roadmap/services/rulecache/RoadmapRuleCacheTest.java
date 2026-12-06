package com.utn.tpi.roadmap.services.rulecache;

import com.utn.tpi.roadmap.graph.sync.GraphStructureChanged;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Caché de reglas por roadmap (T-18.4): carga una vez, se invalida al
 * confirmar una edición o al vencer, y no se usa fuera de lectura.
 */
@ExtendWith(MockitoExtension.class)
class RoadmapRuleCacheTest {

    /** Carga de mentira, para contar las idas a la base. */
    @Mock
    private RoadmapRulesLoader loader;

    /** Reloj manual de Caffeine. */
    private final AtomicLong nanos = new AtomicLong();

    /** Si la transacción simulada es de solo lectura. */
    private boolean readOnly = true;

    /** Roadmap de la foto. */
    private final UUID roadmapId = UUID.randomUUID();

    /** Nodo por el que se consulta. */
    private final UUID nodeId = UUID.randomUUID();

    /** Otro nodo del mismo roadmap. */
    private final UUID siblingId = UUID.randomUUID();

    /** Foto del roadmap. */
    private final RoadmapRules rules = new RoadmapRules(roadmapId,
            Map.of(nodeId, new OwnerRules(null, PrerequisiteMode.AND, List.of()),
                    siblingId, new OwnerRules(null, PrerequisiteMode.AND, List.of())),
            Map.of(), Set.of(nodeId, siblingId), Set.of(), Set.of());

    private RoadmapRuleCache cache() {
        return new RoadmapRuleCache(loader, new RuleCacheProperties(Duration.ofMinutes(5), 10),
                nanos::get, () -> readOnly);
    }

    private void roadmapFound() {
        when(loader.roadmapOf(nodeId)).thenReturn(roadmapId);
        when(loader.load(roadmapId)).thenReturn(rules);
    }

    @Mock
    private Neo4jRuleSnapshots projected;

    @Test
    void graphReadUsesTheProjectedSnapshotFirst() {
        when(projected.rulesOwning(nodeId)).thenReturn(Optional.of(rules));
        RoadmapRuleCache cache = graphCache();
        assertThat(cache.rulesOwning(nodeId)).contains(rules);
        verifyNoInteractions(loader);
    }

    @Test
    void projectedSnapshotIsNotStoredInTheCrossRequestCache() {
        when(projected.rulesOwning(nodeId)).thenReturn(Optional.of(rules), Optional.empty());
        roadmapFound();
        RoadmapRuleCache cache = graphCache();
        assertThat(cache.rulesOwning(nodeId)).contains(rules);
        assertThat(cache.rulesOwning(nodeId)).contains(rules);
        verify(projected, times(2)).rulesOwning(nodeId);
        verify(loader).load(roadmapId);
    }

    @Test
    void graphFailureFallsBackToThePostgresCache() {
        roadmapFound();

        assertThat(graphCache().rulesOwning(nodeId)).contains(rules);

        verify(loader).load(roadmapId);
    }

    @Test
    void writeTransactionsNeverReadEitherSnapshot() {
        readOnly = false;
        assertThat(graphCache().rulesOwning(nodeId)).isEmpty();
        verifyNoInteractions(projected, loader);
    }

    private RoadmapRuleCache graphCache() {
        return new RoadmapRuleCache(loader, new RuleCacheProperties(Duration.ofMinutes(5), 10),
                nanos::get, () -> readOnly, projected);
    }

    @Nested
    class Loading {

        @Test
        void loadsTheRoadmapOnceForManyReads() {
            roadmapFound();
            RoadmapRuleCache cache = cache();

            cache.rulesOwning(nodeId);
            assertThat(cache.rulesOwning(nodeId)).contains(rules);

            verify(loader, times(1)).load(roadmapId);
        }

        @Test
        void resolvesTheRoadmapOfAnOwnerOnce() {
            roadmapFound();
            RoadmapRuleCache cache = cache();

            cache.rulesOwning(nodeId);
            cache.rulesOwning(nodeId);

            verify(loader, times(1)).roadmapOf(nodeId);
        }

        @Test
        void indexesEveryOwnerOfTheLoadedRoadmap() {
            roadmapFound();
            RoadmapRuleCache cache = cache();

            cache.rulesOwning(nodeId);
            assertThat(cache.rulesOwning(siblingId)).contains(rules);

            verify(loader, never()).roadmapOf(siblingId);
        }

        @Test
        void anUnknownOwnerIsLeftToTheDatabase() {
            UUID unknown = UUID.randomUUID();
            when(loader.roadmapOf(unknown)).thenReturn(null);

            assertThat(cache().rulesOwning(unknown)).isEmpty();

            verify(loader, never()).load(roadmapId);
        }
    }

    @Nested
    class Invalidation {

        @Test
        void aConfirmedEditReloadsTheRoadmap() {
            roadmapFound();
            RoadmapRuleCache cache = cache();
            cache.rulesOwning(nodeId);

            cache.onStructureChanged(new GraphStructureChanged(Set.of(roadmapId)));
            cache.rulesOwning(nodeId);

            verify(loader, times(2)).load(roadmapId);
        }

        @Test
        void anEditOfAnotherRoadmapKeepsThePhoto() {
            roadmapFound();
            RoadmapRuleCache cache = cache();
            cache.rulesOwning(nodeId);

            cache.onStructureChanged(new GraphStructureChanged(Set.of(UUID.randomUUID())));
            cache.rulesOwning(nodeId);

            verify(loader, times(1)).load(roadmapId);
        }

        @Test
        void thePhotoExpiresAfterTheTtl() {
            roadmapFound();
            RoadmapRuleCache cache = cache();
            cache.rulesOwning(nodeId);

            nanos.addAndGet(Duration.ofMinutes(6).toNanos());
            cache.rulesOwning(nodeId);

            verify(loader, times(2)).load(roadmapId);
        }

        @Test
        void thePhotoSurvivesBeforeTheTtl() {
            roadmapFound();
            RoadmapRuleCache cache = cache();
            cache.rulesOwning(nodeId);

            nanos.addAndGet(Duration.ofMinutes(4).toNanos());
            cache.rulesOwning(nodeId);

            verify(loader, times(1)).load(roadmapId);
        }
    }

    @Nested
    class Bypass {

        @Test
        void insideAWriteTransactionNeverLoads() {
            readOnly = false;

            assertThat(cache().rulesOwning(nodeId)).isEmpty();

            verifyNoInteractions(loader);
        }
    }
}
