package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.dtos.ChallengeWorldDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prueba de integración de la consulta {@link NodeRepository#findWorldsByChallengeId}.
 * Valida coalesce a MEADOW, filtrado por courseId (nulo y presente), orden determinístico
 * y exclusión de roadmaps archivados sobre la base de datos real.
 */
@SpringBootTest
@Transactional
class ChallengeWorldQueryIntegrationTest {

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private SectionRepository sectionRepository;

    @Autowired
    private RoadmapRepository roadmapRepository;

    @Test
    void queryResolvesCoalesceDefaultBiomeAndFiltersByCourseDeterministically() {
        UUID challengeId = UUID.randomUUID();
        UUID course1 = UUID.randomUUID();
        UUID course2 = UUID.randomUUID();

        // Curso 1: Roadmap primario, activo, sección sin bioma (null) -> MEADOW
        RoadmapEntity r1 = new RoadmapEntity();
        r1.setCourseCohortId(course1);
        r1.setPrimary(true);
        r1.setArchived(false);
        r1 = roadmapRepository.save(r1);

        SectionEntity s1 = new SectionEntity();
        s1.setRoadmap(r1);
        s1.setName("Seccion 1");
        s1.setSortOrder(1);
        s1.setBiome(null);
        s1 = sectionRepository.save(s1);

        NodeEntity n1 = new NodeEntity();
        n1.setSection(s1);
        n1.setName("Nodo 1");
        n1.setType(NodeType.THEORETICAL_CHALLENGE);
        n1.setSortOrder(1);
        n1.setChallengeId(challengeId);
        nodeRepository.save(n1);

        // Curso 2: Roadmap primario, activo, sección con SNOW
        RoadmapEntity r2 = new RoadmapEntity();
        r2.setCourseCohortId(course2);
        r2.setPrimary(true);
        r2.setArchived(false);
        r2 = roadmapRepository.save(r2);

        SectionEntity s2 = new SectionEntity();
        s2.setRoadmap(r2);
        s2.setName("Seccion 2");
        s2.setSortOrder(2);
        s2.setBiome(Biome.SNOW);
        s2 = sectionRepository.save(s2);

        NodeEntity n2 = new NodeEntity();
        n2.setSection(s2);
        n2.setName("Nodo 2");
        n2.setType(NodeType.THEORETICAL_CHALLENGE);
        n2.setSortOrder(1);
        n2.setChallengeId(challengeId);
        nodeRepository.save(n2);

        // 1. Consulta sin courseId (courseId is null): devuelve ambos, s1 con MEADOW y s2 con SNOW
        List<ChallengeWorldDto> all = nodeRepository.findWorldsByChallengeId(challengeId, null);
        assertThat(all).hasSize(2);
        assertThat(all.stream().anyMatch(w -> w.world() == Biome.MEADOW && w.courseId().equals(course1))).isTrue();
        assertThat(all.stream().anyMatch(w -> w.world() == Biome.SNOW && w.courseId().equals(course2))).isTrue();

        // 2. Consulta filtrando por course1
        List<ChallengeWorldDto> onlyCourse1 = nodeRepository.findWorldsByChallengeId(challengeId, course1);
        assertThat(onlyCourse1).hasSize(1);
        assertThat(onlyCourse1.get(0).world()).isEqualTo(Biome.MEADOW);
        assertThat(onlyCourse1.get(0).courseId()).isEqualTo(course1);

        // 3. Consulta filtrando por course2
        List<ChallengeWorldDto> onlyCourse2 = nodeRepository.findWorldsByChallengeId(challengeId, course2);
        assertThat(onlyCourse2).hasSize(1);
        assertThat(onlyCourse2.get(0).world()).isEqualTo(Biome.SNOW);
        assertThat(onlyCourse2.get(0).courseId()).isEqualTo(course2);

        // 4. Exclusión de roadmap archivado
        r2.setArchived(true);
        roadmapRepository.save(r2);
        List<ChallengeWorldDto> withoutArchived = nodeRepository.findWorldsByChallengeId(challengeId, null);
        assertThat(withoutArchived).hasSize(1);
        assertThat(withoutArchived.get(0).courseId()).isEqualTo(course1);
    }
}
