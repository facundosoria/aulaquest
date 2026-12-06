package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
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
 * Tabla {@code unlock_rule_group}: un grupo AND/OR de la regla de desbloqueo de
 * un nodo o de una sección, con XP mínimo opcional (HU-58 y HU-59). El grupo
 * raíz no tiene padre; los demás cuelgan de otro grupo. Editar la regla da de
 * baja todo su árbol y guarda uno nuevo: nunca hay borrado físico.
 */
@Entity
@Table(name = "unlock_rule_group")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class UnlockRuleGroupEntity extends BaseEntity {

    /** Cohorte del curso a la que pertenece la regla (RF-NFR-01). */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Nodo o sección que se desbloquea con esta regla. */
    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    /** Si el dueño es un nodo o una sección. */
    @Enumerated(EnumType.STRING)
    @Column(name = "owner_type", nullable = false)
    private RuleOwnerType ownerType;

    /** Grupo del que cuelga; nulo en el grupo raíz. */
    @Column(name = "parent_group_id")
    private UUID parentGroupId;

    /** Cómo combina sus operandos. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PrerequisiteMode op;

    /** XP mínimo del alumno; nulo si no hay. */
    @Column(name = "min_xp")
    private Long minXp;

    /** Posición entre los operandos y grupos hermanos. */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
