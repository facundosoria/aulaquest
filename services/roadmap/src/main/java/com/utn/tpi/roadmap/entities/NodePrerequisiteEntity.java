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
 * Tabla {@code node_prerequisite}: arista de HU-02, mínima para que el
 * gate de HU-15 evalúe {@code prerequisite_pending}. El editor de estas
 * aristas (alta/baja desde el grafo) es responsabilidad de HU-02.
 */
@Entity
@Table(name = "node_prerequisite")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class NodePrerequisiteEntity extends BaseEntity {

    /** Nodo que exige el prerrequisito. */
    @Column(name = "node_id", nullable = false)
    private UUID nodeId;

    /** Nodo que hay que haber superado antes. */
    @Column(name = "prerequisite_node_id", nullable = false)
    private UUID prerequisiteNodeId;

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
