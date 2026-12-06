package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Tabla {@code section_prerequisite}: arista de prerrequisito entre dos
 * unidades del mismo roadmap. La unidad exige tener completa (todos sus
 * nodos obligatorios superados) a la prerrequisito antes de entrar.
 * Misma baja lógica que {@code node_prerequisite}: nunca hay borrado físico.
 */
@Entity
@Table(name = "section_prerequisite")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class SectionPrerequisiteEntity extends BaseEntity {

    /** Unidad que exige el prerrequisito. */
    @Column(name = "section_id", nullable = false)
    private UUID sectionId;

    /** Unidad que hay que tener completa antes. */
    @Column(name = "prerequisite_section_id", nullable = false)
    private UUID prerequisiteSectionId;

    /** Origen de baja coordinada; null indica baja manual o antigua. */
    @Column(name = "deleted_with_section_id")
    private UUID deletedWithSectionId;

    /**
     * Conserva el origen de la baja hasta que ambos extremos puedan restaurarse.
     * @param originSectionId sección que se retira
     * @param at instante de la baja coordinada
     */
    public void softDeleteWithSection(UUID originSectionId, Instant at) {
        super.softDelete(at);
        deletedWithSectionId = Objects.requireNonNull(originSectionId, "originSectionId");
    }

    /**
     * Una baja explícita no debe quedar pendiente de restauración automática.
     * @param at instante de la baja
     */
    @Override
    public void softDelete(Instant at) {
        super.softDelete(at);
        setDeletedWithSectionId(null);
    }

    /** Una restauración consume el origen pendiente, incluso si fue explícita. */
    @Override
    public void softRestore() {
        super.softRestore();
        setDeletedWithSectionId(null);
    }
}
