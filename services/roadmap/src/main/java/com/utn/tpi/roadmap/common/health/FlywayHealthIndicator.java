package com.utn.tpi.roadmap.common.health;

import lombok.RequiredArgsConstructor;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Estado de las migraciones de Flyway, como componente {@code flyway} del
 * grupo de readiness. Está {@code DOWN} si queda alguna migración pendiente o
 * alguna falló; así el servicio no recibe tráfico (ni figura {@code UP} en
 * Eureka) con un esquema a medio aplicar.
 */
@Component
@RequiredArgsConstructor
public class FlywayHealthIndicator implements HealthIndicator {

    /** Flyway del contexto, el mismo que migra la base al arrancar. */
    private final Flyway flyway;

    /**
     * Consulta el estado de las migraciones.
     * @return {@code UP} con la versión vigente, o {@code DOWN} con el motivo
     */
    @Override
    public Health health() {
        try {
            MigrationInfoService info = flyway.info();
            boolean failed = Arrays.stream(info.all()).anyMatch(migration -> migration.getState().isFailed());
            if (failed) {
                return Health.down().withDetail("failedMigrations", true).build();
            }
            int pending = info.pending().length;
            if (pending > 0) {
                return Health.down().withDetail("pendingMigrations", pending).build();
            }
            MigrationInfo current = info.current();
            String version = current == null ? "none" : current.getVersion().getVersion();
            return Health.up().withDetail("version", version).build();
        } catch (FlywayException e) {
            return Health.down(e).build();
        }
    }
}
