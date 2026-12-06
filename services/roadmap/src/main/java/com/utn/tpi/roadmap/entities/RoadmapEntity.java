package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.SectionSource;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Tabla {@code roadmap}: uno o más roadmaps por curso, uno de ellos el
 * principal (HT-17).
 */
@Entity
@Table(name = "roadmap")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class RoadmapEntity extends BaseEntity {

    /** Nombre del roadmap que el curso crea solo (primera unidad o sync). */
    public static final String PRIMARY_NAME = "Roadmap principal";

    /** Largo máximo del nombre (V45). */
    public static final int NAME_MAX_LENGTH = 120;

    /** Organization that owns this roadmap. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte (Courses, courseCohortId); puede tener varios roadmaps. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /**
     * Nombre visible (HU-57); único por curso entre los vigentes, sin distinguir
     * mayúsculas (V45).
     */
    @Column(nullable = false, length = NAME_MAX_LENGTH)
    private String name = PRIMARY_NAME;

    /**
     * Principal de la cohorte: el que resuelven las rutas por curso. La base
     * admite uno solo por cohorte (índice único parcial, V27).
     */
    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    /** Curso archivado. */
    @Column(nullable = false)
    private boolean archived;

    /** Oculto a los alumnos, no al staff; reversible (archivar no lo es). */
    @Column(name = "hidden", nullable = false)
    private boolean hidden;

    /** A dónde suma el XP ganado en el roadmap (T-17.3); COURSE por defecto. */
    @Enumerated(EnumType.STRING)
    @Column(name = "progress_scope", nullable = false)
    private ProgressScope progressScope = ProgressScope.COURSE;

    /** Criterio de orden del ranking del roadmap (T-45.11); XP por defecto. */
    @Enumerated(EnumType.STRING)
    @Column(name = "ranking_order", nullable = false)
    private RankingOrder rankingOrder = RankingOrder.XP;

    /**
     * Lo ven todos los alumnos del curso (HU-61); si es false, solo los de
     * {@link #groupIds}. TRUE por defecto, como los roadmaps anteriores a V58.
     */
    @Column(name = "visible_to_all", nullable = false)
    private boolean visibleToAll = true;

    /** Comisiones de Courses que ven el roadmap cuando no es para todos (T-61.1). */
    @ElementCollection
    @CollectionTable(name = "roadmap_group", joinColumns = @JoinColumn(name = "roadmap_id"))
    @Column(name = "group_id", nullable = false)
    private Set<UUID> groupIds = new LinkedHashSet<>();

    /**
     * Origen de las unidades (T-19.3): si el sync de Courses las mantiene
     * ({@code COURSE}, por defecto) o si son propias del profesor ({@code OWN}).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "section_source", nullable = false)
    private SectionSource sectionSource = SectionSource.COURSE;

    /** Secciones en orden. */
    @OneToMany(mappedBy = "roadmap")
    @OrderBy("sortOrder")
    private List<SectionEntity> sections = new ArrayList<>();

    /**
     * Arma el modelo con todas sus secciones y nodos.
     * @return el modelo
     */
    public Roadmap toModel() {
        return Roadmap.builder()
                .id(getId())
                .courseCohortId(courseCohortId)
                .archived(archived)
                .progressScope(progressScope)
                .rankingOrder(rankingOrder)
                .sections(sections.stream().map(SectionEntity::toModel).toList())
                .build();
    }
}
