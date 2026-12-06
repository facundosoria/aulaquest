package com.utn.tpi.roadmap.layout;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Documento visual compartido y su revisión monotónica. */
@Entity
@Table(name = "roadmap_layout")
@Getter
@Setter
@NoArgsConstructor
public class RoadmapLayoutEntity {
    /** Roadmap dueño del documento. */
    @Id
    @Column(name = "roadmap_id")
    private UUID roadmapId;

    /** Revisión monotónica. */
    @Column(nullable = false)
    private long version;

    /** Documento visual serializado. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String document;

    /** Último editor. */
    @Column(name = "updated_by")
    private UUID updatedBy;

    /** Momento de la última escritura. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
