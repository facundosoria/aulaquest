package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import com.utn.tpi.roadmap.models.RankingOrder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Caché corta de la vista completa del profesor para el ranking paginado:
 * vencimiento, apagado con TTL cero, vistas que no se guardan y configuración.
 */
class RankingPageCacheTest {

    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final XpScope scope = XpScope.ofCourse(UUID.randomUUID());

    private static StaffRankingView view(RankingDataStatus status) {
        return new StaffRankingView(List.of(), null, 0, status, Instant.now(), List.of(), RankingOrder.XP,
                null, null, null, null);
    }

    private RankingPageCache cache(Duration ttl) {
        return new RankingPageCache(new RankingPageCacheProperties(ttl, 10), nanos::get);
    }

    @Test
    @DisplayName("Devuelve la vista guardada hasta que vence el TTL")
    void keepsTheViewUntilTtl() {
        RankingPageCache cache = cache(Duration.ofSeconds(10));
        StaffRankingView fresh = view(RankingDataStatus.FRESH);
        cache.put(scope, null, fresh);

        nanos.addAndGet(Duration.ofSeconds(10).toNanos() - 1);
        assertThat(cache.get(scope, null)).contains(fresh);

        nanos.addAndGet(2);
        assertThat(cache.get(scope, null)).isEmpty();
    }

    @Test
    @DisplayName("Separa por ámbito y por comisión")
    void separatesByScopeAndGroup() {
        RankingPageCache cache = cache(Duration.ofSeconds(10));
        UUID group = UUID.randomUUID();
        StaffRankingView fresh = view(RankingDataStatus.FRESH);
        cache.put(scope, group, fresh);

        assertThat(cache.get(scope, group)).contains(fresh);
        assertThat(cache.get(scope, null)).isEmpty();
        assertThat(cache.get(scope, UUID.randomUUID())).isEmpty();
        assertThat(cache.get(new XpScope(scope.courseCohortId(), UUID.randomUUID()), group)).isEmpty();
    }

    @Test
    @DisplayName("Al actualizar los ajustes descarta todos los ámbitos y comisiones de esa cohorte")
    void invalidatesOnlyTheUpdatedCourse() {
        RankingPageCache cache = cache(Duration.ofSeconds(10));
        UUID group = UUID.randomUUID();
        XpScope ownRoadmap = new XpScope(scope.courseCohortId(), UUID.randomUUID());
        XpScope otherCourse = XpScope.ofCourse(UUID.randomUUID());
        StaffRankingView fresh = view(RankingDataStatus.FRESH);
        cache.put(scope, null, fresh);
        cache.put(scope, group, fresh);
        cache.put(ownRoadmap, group, fresh);
        cache.put(otherCourse, null, fresh);

        cache.onSettingsChanged(new CourseRankingSettingsService.SettingsChanged(scope.courseCohortId()));

        assertThat(cache.get(scope, null)).isEmpty();
        assertThat(cache.get(scope, group)).isEmpty();
        assertThat(cache.get(ownRoadmap, group)).isEmpty();
        assertThat(cache.get(otherCourse, null)).contains(fresh);
    }

    @Test
    @DisplayName("No guarda vistas DEGRADED ni STALE")
    void onlyKeepsFreshViews() {
        RankingPageCache cache = cache(Duration.ofSeconds(10));

        cache.put(scope, null, view(RankingDataStatus.DEGRADED));
        assertThat(cache.get(scope, null)).isEmpty();

        cache.put(scope, null, view(RankingDataStatus.STALE));
        assertThat(cache.get(scope, null)).isEmpty();
    }

    @Test
    @DisplayName("Con TTL cero queda apagada: no guarda nada")
    void zeroTtlDisablesIt() {
        RankingPageCacheProperties properties = new RankingPageCacheProperties(Duration.ZERO, 10);
        RankingPageCache cache = new RankingPageCache(properties, nanos::get);

        cache.put(scope, null, view(RankingDataStatus.FRESH));

        assertThat(properties.enabled()).isFalse();
        assertThat(cache.get(scope, null)).isEmpty();
    }

    @Test
    @DisplayName("Un TTL negativo es inválido")
    void negativeTtlIsRejected() {
        assertThatThrownBy(() -> new RankingPageCacheProperties(Duration.ofSeconds(-1), 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.ranking.page-cache.ttl");
    }

    @Test
    @DisplayName("La configuración por defecto es 10 s y 200 vistas")
    void defaultsAreTenSecondsAndTwoHundredViews() {
        new ApplicationContextRunner().withUserConfiguration(Props.class).run(context -> {
            RankingPageCacheProperties properties = context.getBean(RankingPageCacheProperties.class);
            assertThat(properties.ttl()).isEqualTo(Duration.ofSeconds(10));
            assertThat(properties.maxSize()).isEqualTo(200);
        });
    }

    @Test
    @DisplayName("Se puede configurar el TTL y apagar la caché con 0s")
    void ttlIsConfigurable() {
        new ApplicationContextRunner().withUserConfiguration(Props.class)
                .withPropertyValues("app.ranking.page-cache.ttl=0s", "app.ranking.page-cache.max-size=5")
                .run(context -> {
                    RankingPageCacheProperties properties = context.getBean(RankingPageCacheProperties.class);
                    assertThat(properties.enabled()).isFalse();
                    assertThat(properties.maxSize()).isEqualTo(5);
                });
    }

    @Test
    @DisplayName("Un TTL negativo configurado impide el arranque")
    void negativeConfiguredTtlFailsStartup() {
        new ApplicationContextRunner().withUserConfiguration(Props.class)
                .withPropertyValues("app.ranking.page-cache.ttl=-5s")
                .run(context -> assertThat(context).hasFailed());
    }

    @EnableConfigurationProperties(RankingPageCacheProperties.class)
    static class Props {
    }
}
