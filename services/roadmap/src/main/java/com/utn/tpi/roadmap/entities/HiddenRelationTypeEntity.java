package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.graph.model.RelationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/**
 * Tabla {@code roadmap_hidden_relation_type}: un tipo de relación que el
 * profesor ocultó en el mapa del roadmap (HU-65 CA3). Fila vigente = oculto.
 */
@Entity
@Table(name = "roadmap_hidden_relation_type")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class HiddenRelationTypeEntity extends BaseEntity {

    /** Roadmap donde el tipo está oculto. */
    @Column(name = "roadmap_id", nullable = false)
    private UUID roadmapId;

    /** Tipo oculto; también REQUIRES, que se oculta sin dejar de bloquear. */
    @Enumerated(EnumType.STRING)
    @Column(name = "relation_type", nullable = false)
    private RelationType relationType;
}
