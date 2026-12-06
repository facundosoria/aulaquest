package com.utn.tpi.roadmap.graph.repositories;

import com.utn.tpi.roadmap.graph.model.GraphRoadmap;
import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Roadmaps en Neo4j, con toda su estructura (DEC-017).
 */
public interface GraphRoadmapRepository extends Neo4jRepository<GraphRoadmap, UUID> {

    /**
     * Roadmap principal vigente de un curso: el que resuelven las rutas por curso.
     *
     * @param courseCohortId cohorte del curso
     * @return el principal, o vacío si el curso no tiene uno vigente
     */
    @Query("""
            MATCH (r:Roadmap {courseCohortId: $courseCohortId, primary: true})
            WHERE r.deletedAt IS NULL
            RETURN r""")
    Optional<GraphRoadmap> findPrimaryOf(@Param("courseCohortId") UUID courseCohortId);
}
