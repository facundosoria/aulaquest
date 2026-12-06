package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.graph.model.RelationType;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Relación informativa del catálogo (HU-65, T-65.5): no bloquea el desbloqueo.
 * La comparten {@code node_relation} y {@code section_relation} (V38).
 */
@MappedSuperclass
@Getter
@Setter
@NoArgsConstructor
public abstract class TypedRelationEntity extends BaseEntity {

    // REQUIRES nunca llega a estas tablas: vive en node_prerequisite y
    // section_prerequisite, que leen el gate y las reglas (DEC-021). El CHECK
    // de V38 lo rechaza aunque el servicio se equivoque.

    /** Roadmap de las dos piezas; sirve para listar sin recorrer secciones. */
    @Column(name = "roadmap_id", nullable = false)
    private UUID roadmapId;

    /** Origen de la relación («el origen pertenece al destino»). */
    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    /** Destino de la relación. */
    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    /** Uno de los cuatro tipos que no bloquean. */
    @Enumerated(EnumType.STRING)
    @Column(name = "relation_type", nullable = false)
    private RelationType relationType;

    /** Nombre propio de la arista; null = el nombre del tipo. */
    @Column(name = "label")
    private String label;

    /** false = la arista no se dibuja para el alumno. */
    @Column(name = "visible", nullable = false)
    private boolean visible = true;
}
