package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.BoundaryNodeOrder;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.Section;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Tabla {@code section}.
 */
@Entity
@Table(name = "section")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class SectionEntity extends BaseEntity {

    /** Roadmap al que pertenece. */
    @ManyToOne(optional = false)
    @JoinColumn(name = "roadmap_id")
    private RoadmapEntity roadmap;

    /** Nombre visible. */
    @Column(nullable = false)
    private String name;

    /** Posición dentro del roadmap. */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /**
     * Sección de Courses a la que está anclada la unidad (HU-36).
     * Null en las unidades creadas a mano en el editor; sin FK (otro servicio).
     */
    @Column(name = "course_section_id")
    private UUID courseSectionId;

    /**
     * Visibilidad para el alumno (espejo de {@code is_visible} de Courses).
     * {@code false} oculta la unidad sin darla de baja; se conserva con sus
     * nodos. Las unidades manuales nacen visibles.
     */
    @Column(name = "visible", nullable = false)
    private boolean visible = true;

    /** Inicio de la ventana de disponibilidad; null = sin límite inferior. */
    @Column(name = "available_from")
    private Instant availableFrom;

    /** Fin de la ventana de disponibilidad; null = sin límite superior. */
    @Column(name = "available_until")
    private Instant availableUntil;

    /** Bioma visual del mapa (RF-CUR-04); null = pradera en el front. */
    @Enumerated(EnumType.STRING)
    @Column(name = "biome")
    private Biome biome;

    /** Cómo combina sus prerrequisitos de unidad: todos (AND) o alguno (OR). */
    @Enumerated(EnumType.STRING)
    @Column(name = "prerequisite_mode", nullable = false)
    private PrerequisiteMode prerequisiteMode = PrerequisiteMode.AND;

    /** Nodos en orden. */
    @OneToMany(mappedBy = "section")
    @OrderBy("sortOrder")
    private List<NodeEntity> nodes = new ArrayList<>();

    /**
     * Sección que contiene a esta subsección (HU-58 CA6, T-58.2); null en las
     * raíces. Puede ser otra subsección, como en Courses. No cambia después del alta.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_section_id", updatable = false)
    private SectionEntity parentSection;

    /** Subsecciones vigentes, en orden relativo entre hermanas. */
    @OneToMany(mappedBy = "parentSection")
    @OrderBy("sortOrder")
    private List<SectionEntity> subsections = new ArrayList<>();

    /**
     * Indica si es una subsección (zona dentro de otra unidad).
     * @return true si tiene unidad padre
     */
    public boolean isSubsection() {
        return parentSection != null;
    }

    /**
     * Si el alumno la recibe (T-58.2): visible ella y todas las secciones que
     * la contienen. Una zona visible dentro de una oculta no le llega.
     * @return true si el alumno la ve
     */
    public boolean isVisibleToStudent() {
        for (SectionEntity section = this; section != null; section = section.getParentSection()) {
            if (!section.isVisible()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Cuántas secciones la contienen: 0 en una unidad, 1 en una zona de una unidad.
     * @return el nivel de anidamiento
     */
    public int depth() {
        int depth = 0;
        for (SectionEntity section = parentSection; section != null; section = section.getParentSection()) {
            depth++;
        }
        return depth;
    }

    /**
     * Ids de las secciones que la contienen, del padre hacia la raíz.
     * @return los ancestros; vacío en una unidad raíz
     */
    public List<UUID> ancestorIds() {
        List<UUID> ids = new ArrayList<>();
        for (SectionEntity section = parentSection; section != null; section = section.getParentSection()) {
            ids.add(section.getId());
        }
        return ids;
    }

    /**
     * Subsecciones vigentes a cualquier profundidad: sus zonas y las de ellas.
     * @return las descendientes, cada zona antes que las suyas
     */
    public List<SectionEntity> descendants() {
        List<SectionEntity> all = new ArrayList<>();
        for (SectionEntity zone : subsections) {
            all.add(zone);
            all.addAll(zone.descendants());
        }
        return all;
    }

    /**
     * Id de la unidad padre, sin cargarla.
     * @return el id del padre, o null si es raíz
     */
    public UUID parentSectionId() {
        return parentSection != null ? parentSection.getId() : null;
    }

    /**
     * Arma el modelo con sus nodos.
     * @return el modelo
     */
    public Section toModel() {
        return Section.builder()
                .id(getId())
                .parentSectionId(parentSectionId())
                .name(name)
                .sortOrder(sortOrder)
                .courseSectionId(courseSectionId)
                .visible(visible)
                .availableFrom(availableFrom)
                .availableUntil(availableUntil)
                .biome(biome)
                .prerequisiteMode(prerequisiteMode)
                .nodes(nodes.stream().map(NodeEntity::toModel).sorted(BoundaryNodeOrder.NODES).toList())
                .build();
    }
}
