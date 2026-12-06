package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Tarea programada para recalcular la disponibilidad de desafíos obligatorios
 * y opcionales (#252). Es el único mecanismo de backfill: la primera corrida
 * ocurre después del arranque y luego se repite a diario. Refleja aperturas de
 * ventanas de fecha, desafíos creados/editados por profesores o bajas del Motor.
 */
@Component
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class MandatoryAvailabilityScheduler {

    /** Recálculo transaccional por estudiante. */
    private final MandatoryAvailabilityRecalculator recalculator;

    /** Enumerates organizations without opening an unscoped Hibernate session. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the organization-aware availability job.
     * @param availabilityRecalculator recalculation with a transaction per student
     * @param organizationJdbc JDBC lookup of active enrollment organizations
     */
    public MandatoryAvailabilityScheduler(MandatoryAvailabilityRecalculator availabilityRecalculator,
                                         JdbcTemplate organizationJdbc) {
        this.recalculator = availabilityRecalculator;
        this.jdbc = organizationJdbc;
    }

    /**
     * Backfill inicial y recálculo periódico. El retraso inicial evita competir
     * con el arranque; el {@code fixedDelay} espera a que termine la corrida
     * anterior antes de contar el próximo día.
     */
    @Scheduled(
            scheduler = MandatoryAvailabilitySchedulingConfig.SCHEDULER,
            initialDelayString = "${app.features.mandatory-availability.initial-delay:60000}",
            fixedDelayString = "${app.features.mandatory-availability.scheduled-delay:86400000}"
    )
    public void runScheduledRecalculation() {
        log.info("Ejecutando recálculo programado de disponibilidad de desafíos...");
        for (UUID organizationId : organizationsWithActiveEnrollments()) {
            try {
                OrganizationContext.withOrganization(organizationId, recalculator::recalculateAllActive);
            } catch (RuntimeException exception) {
                log.error("Availability recalculation failed for organization {}", organizationId, exception);
            }
        }
    }

    private List<UUID> organizationsWithActiveEnrollments() {
        return jdbc.query("SELECT DISTINCT organization_id FROM student_course "
                        + "WHERE active = TRUE AND deleted_at IS NULL ORDER BY organization_id",
                (resultSet, rowNumber) -> UUID.fromString(resultSet.getString(1)));
    }
}
