package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLRestriction;

/**
 * Tabla {@code section_relation}: relación informativa entre dos secciones del
 * mismo roadmap (HU-65, T-65.5).
 */
@Entity
@Table(name = "section_relation")
@SQLRestriction("deleted_at IS NULL")
@NoArgsConstructor
public class SectionRelationEntity extends TypedRelationEntity {
}
