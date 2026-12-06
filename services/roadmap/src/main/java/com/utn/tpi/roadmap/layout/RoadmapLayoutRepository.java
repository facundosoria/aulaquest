package com.utn.tpi.roadmap.layout;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Persistencia del documento visual. */
public interface RoadmapLayoutRepository extends JpaRepository<RoadmapLayoutEntity, UUID> {
}
