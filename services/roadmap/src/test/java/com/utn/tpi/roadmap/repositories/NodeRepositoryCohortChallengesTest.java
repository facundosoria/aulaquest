package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Consulta {@link NodeRepository#findDistinctChallengeIdsByCohort}: desafíos asignados
 * en una cohorte, sin repetidos, sin nodos sin desafío, de otras cohortes ni dados de baja.
 */
@SpringBootTest
@Transactional
class NodeRepositoryCohortChallengesTest {

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private SectionRepository sectionRepository;

    @Autowired
    private RoadmapRepository roadmapRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final UUID cohort = UUID.randomUUID();

    @Test
    void returnsEachChallengeOnceAcrossNodes() {
        SectionEntity section = section(cohort);
        UUID challenge = UUID.randomUUID();
        node(section, challenge, 1);
        node(section, challenge, 2);

        assertThat(nodeRepository.findDistinctChallengeIdsByCohort(cohort)).containsExactly(challenge);
    }

    @Test
    void ignoresNodesWithoutChallenge() {
        SectionEntity section = section(cohort);
        node(section, null, 1);

        assertThat(nodeRepository.findDistinctChallengeIdsByCohort(cohort)).isEmpty();
    }

    @Test
    void ignoresOtherCohorts() {
        UUID mine = UUID.randomUUID();
        node(section(cohort), mine, 1);
        node(section(UUID.randomUUID()), UUID.randomUUID(), 1);

        assertThat(nodeRepository.findDistinctChallengeIdsByCohort(cohort)).containsExactly(mine);
    }

    @Test
    void ignoresTheSameCohortInAnotherOrganization() {
        UUID mine = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // Own transaction: the tenant is fixed per Hibernate session, so the foreign rows need their own.
        // Written first and committed, so it does not wait on this test's own uncommitted rows.
        OrganizationContext.withOrganization(UUID.randomUUID(),
                () -> separate.executeWithoutResult(status -> node(section(cohort, false), foreign, 1)));
        node(section(cohort), mine, 1);

        assertThat(nodeRepository.findDistinctChallengeIdsByCohort(cohort)).containsExactly(mine);
        assertThat(nodeRepository.findDistinctChallengeIdsByCohortForOrganization(cohort, UUID.randomUUID()))
                .isEmpty();
    }

    @Test
    void ignoresNodesOfArchivedRoadmaps() {
        UUID mine = UUID.randomUUID();
        node(section(cohort), mine, 1);
        node(archivedSection(cohort), UUID.randomUUID(), 1);

        assertThat(nodeRepository.findDistinctChallengeIdsByCohort(cohort)).containsExactly(mine);
    }

    @Test
    void ignoresSoftDeletedNodes() {
        SectionEntity section = section(cohort);
        UUID alive = UUID.randomUUID();
        node(section, alive, 1);
        NodeEntity deleted = node(section, UUID.randomUUID(), 2);
        deleted.softDelete();
        nodeRepository.saveAndFlush(deleted);

        List<UUID> ids = nodeRepository.findDistinctChallengeIdsByCohort(cohort);

        assertThat(ids).containsExactly(alive);
    }

    @Test
    void returnsTheIdsInAscendingOrder() {
        SectionEntity section = section(cohort);
        List<UUID> expected = java.util.stream.IntStream.rangeClosed(1, 30)
                .mapToObj(index -> new UUID(0L, index)).toList();
        for (int index = expected.size() - 1; index >= 0; index--) {
            node(section, expected.get(index), expected.size() - index);
        }

        assertThat(nodeRepository.findDistinctChallengeIdsByCohort(cohort)).containsExactlyElementsOf(expected);
    }

    private SectionEntity section(UUID courseCohortId) {
        return section(courseCohortId, true);
    }

    private SectionEntity archivedSection(UUID courseCohortId) {
        return section(courseCohortId, false, true);
    }

    private SectionEntity section(UUID courseCohortId, boolean primary) {
        return section(courseCohortId, primary, false);
    }

    private SectionEntity section(UUID courseCohortId, boolean primary, boolean archived) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setPrimary(primary);
        if (!primary) {
            roadmap.setName(archived ? "Archived" : "Foreign");
        }
        roadmap.setArchived(archived);
        roadmap = roadmapRepository.save(roadmap);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(1);
        return sectionRepository.save(section);
    }

    private NodeEntity node(SectionEntity section, UUID challengeId, int order) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setName("Nodo " + order);
        node.setType(NodeType.THEORETICAL_CHALLENGE);
        node.setSortOrder(order);
        node.setChallengeId(challengeId);
        return nodeRepository.saveAndFlush(node);
    }
}
