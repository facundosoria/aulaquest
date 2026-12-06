package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.rules.RuleElementType;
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
 * Tabla {@code unlock_rule_operand}: una hoja de la regla, o sea un nodo o una
 * sección que el alumno tiene que haber superado. No lleva clave foránea hacia
 * el elemento porque el destino depende del tipo de dueño de la regla.
 */
@Entity
@Table(name = "unlock_rule_operand")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class UnlockRuleOperandEntity extends BaseEntity {

    /** Cohorte del curso a la que pertenece la regla (RF-NFR-01). */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Grupo al que pertenece. */
    @Column(name = "group_id", nullable = false)
    private UUID groupId;

    /** Nodo o sección requerida. */
    @Column(name = "element_id", nullable = false)
    private UUID elementId;

    /** Si el elemento requerido es un nodo o una sección. */
    @Enumerated(EnumType.STRING)
    @Column(name = "element_type", nullable = false)
    private RuleElementType elementType;

    /** Posición entre los operandos y grupos hermanos. */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
