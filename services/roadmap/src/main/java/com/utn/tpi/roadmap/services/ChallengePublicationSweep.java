package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Barrido que respalda al evento CHALLENGE_PUBLISHED: si se perdió, el nodo encendido cuyo desafío
 * ya se publicó no queda trabado. Reconsulta al Motor un lote por organización, los nodos menos
 * revisados primero, y una organización que falla no corta a las demás.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
@Slf4j
public class ChallengePublicationSweep {

    /** Reconciliación compare-and-set de la publicación. */
    private final ChallengePublicationService publication;

    /** Enumerates organizations without opening an unscoped Hibernate session. */
    private final JdbcTemplate jdbc;

    /** Nodos que se revisan por organización en cada pasada. */
    private final int batchSize;

    /**
     * Creates the organization-aware sweep.
     * @param challengePublication reconciliation of the published mirror
     * @param organizationJdbc JDBC lookup of organizations with unpublished nodes
     * @param nodesPerOrganization nodes checked per organization on each pass
     */
    public ChallengePublicationSweep(ChallengePublicationService challengePublication,
                                     JdbcTemplate organizationJdbc,
                                     @Value("${app.features.challenge-publication-sweep.batch-size:50}")
                                     int nodesPerOrganization) {
        this.publication = challengePublication;
        this.jdbc = organizationJdbc;
        this.batchSize = Math.max(1, nodesPerOrganization);
    }

    /**
     * Una pasada del barrido. El {@code fixedDelay} espera a que termine la anterior.
     */
    @Scheduled(
            scheduler = ChallengePublicationSweepSchedulingConfig.SCHEDULER,
            initialDelayString = "${app.features.challenge-publication-sweep.initial-delay:60000}",
            fixedDelayString = "${app.features.challenge-publication-sweep.delay:300000}"
    )
    public void runScheduledSweep() {
        for (UUID organizationId : organizationsWithUnpublishedNodes()) {
            try {
                int flipped = OrganizationContext.withOrganization(organizationId,
                        () -> publication.sweepCurrentOrganization(batchSize));
                if (flipped > 0) {
                    log.info("El barrido marcó {} nodos como publicados en la organización {}", flipped,
                            organizationId);
                }
            } catch (RuntimeException exception) {
                log.error("Challenge publication sweep failed for organization {}", organizationId, exception);
            }
        }
    }

    private List<UUID> organizationsWithUnpublishedNodes() {
        return jdbc.query("SELECT DISTINCT r.organization_id FROM node n "
                        + "JOIN section s ON s.id = n.section_id AND s.deleted_at IS NULL "
                        + "JOIN roadmap r ON r.id = s.roadmap_id AND r.deleted_at IS NULL AND r.archived = FALSE "
                        + "WHERE n.deleted_at IS NULL AND n.challenge_published = FALSE "
                        + "AND n.challenge_unavailable = FALSE AND n.challenge_id IS NOT NULL "
                        + "ORDER BY r.organization_id",
                (resultSet, rowNumber) -> UUID.fromString(resultSet.getString(1)));
    }
}
