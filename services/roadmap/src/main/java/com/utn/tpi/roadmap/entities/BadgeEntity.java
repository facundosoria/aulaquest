package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeIconTier;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/**
 * Tabla {@code badge}: insignia del catálogo (HU-20, T-20.1).
 * Las de origen SYSTEM no tienen cohorte; las TEACHER siempre la tienen.
 */
@Entity
@Table(name = "badge")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class BadgeEntity extends BaseEntity {

    /** Owning organization, null only for a system badge shared by every organization. */
    @Column(name = "organization_id")
    private UUID organizationId;

    /** Cohorte (Courses, courseCohortId); null en las insignias del sistema. */
    @Column(name = "course_cohort_id")
    private UUID courseCohortId;

    /** Quién la definió. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BadgeOrigin origin;

    /** Alcance: logro general o de un nodo. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BadgeType type;

    /** Nombre visible. */
    @Column(nullable = false)
    private String name;

    /** Descripción visible. */
    @Column
    private String description;

    /** Tipo de criterio, uno de {@link BadgeCriterion}. */
    @Enumerated(EnumType.STRING)
    @Column
    private BadgeCriterion criterion;

    /** Valor del criterio cuando lo necesita (por ejemplo, el XP mínimo). */
    @Column(name = "criterion_value")
    private Integer criterionValue;

    /** Nodo de la insignia; obligatorio si es PER_NODE. */
    @Column(name = "node_id")
    private UUID nodeId;

    /** Clave del ícono que dibuja el front, no la imagen. */
    @Column(name = "icon_code", nullable = false)
    private String iconCode;

    /** Metal con el que se pinta el ícono; null conserva los colores originales. */
    @Enumerated(EnumType.STRING)
    @Column(name = "icon_tier")
    private BadgeIconTier iconTier;

    /** Assigns the organization to a teacher-created badge before persistence. */
    @PrePersist
    protected final void assignOrganization() {
        if (origin == BadgeOrigin.TEACHER && organizationId == null) {
            organizationId = OrganizationContext.requireCurrent();
        }
    }
}
