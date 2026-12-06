package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** #474: sólo los roadmaps vigentes de la organización vinculada confirman la cohorte. */
@SpringBootTest
@Transactional
class RoadmapCohortEvidenceTest {

    @Autowired
    private RoadmapCohortEvidence evidence;

    @Autowired
    private RoadmapRepository roadmapRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID cohort = UUID.randomUUID();

    @Test
    void knowsACohortWithARoadmapInTheOrganization() {
        roadmap(cohort);

        assertThat(evidence.knows(cohort)).isTrue();
    }

    @Test
    void doesNotKnowACohortWithoutRoadmaps() {
        roadmap(UUID.randomUUID());

        assertThat(evidence.knows(cohort)).isFalse();
    }

    @Test
    void doesNotKnowACohortWhoseOnlyRoadmapIsDeleted() {
        RoadmapEntity deleted = roadmap(cohort);
        deleted.softDelete();
        roadmapRepository.saveAndFlush(deleted);

        assertThat(evidence.knows(cohort)).isFalse();
    }

    @Test
    void doesNotKnowTheSameCohortInAnotherOrganization() {
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // Own transaction: the tenant is fixed per Hibernate session.
        OrganizationContext.withOrganization(UUID.randomUUID(),
                () -> separate.executeWithoutResult(status -> roadmap(cohort)));

        assertThat(evidence.knows(cohort)).isFalse();
    }

    private RoadmapEntity roadmap(UUID courseCohortId) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setPrimary(true);
        return roadmapRepository.saveAndFlush(roadmap);
    }
}
