package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLRestriction;

/**
 * Tabla {@code node_relation}: relación informativa entre dos nodos del mismo
 * roadmap (HU-65, T-65.5).
 */
@Entity
@Table(name = "node_relation")
@SQLRestriction("deleted_at IS NULL")
@NoArgsConstructor
public class NodeRelationEntity extends TypedRelationEntity {
}
