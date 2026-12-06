package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code student_node_exception}: excepción de un alumno sobre un nodo.
 * Trae un cierre propio y/o intentos permitidos que reemplazan los del nodo.
 * Una fila viva por nodo y alumno.
 */
@Entity
@Table(name = "student_node_exception")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class StudentNodeExceptionEntity extends BaseEntity {

    /** Largo máximo de la nota del profesor (largo de la columna). */
    public static final int NOTE_MAX_LENGTH = 500;

    /** Cohorte del nodo; clave curso-cohorte de la entidad. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Nodo reabierto. */
    @Column(name = "node_id", nullable = false, updatable = false)
    private UUID nodeId;

    /** Alumno beneficiado. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Fin propio de la ventana del alumno; null = la ventana es la del nodo. */
    @Column(name = "available_until")
    private Instant availableUntil;

    /** Intentos permitidos del alumno, en lugar de los del nodo; null = los del nodo. */
    @Column(name = "allowed_retries")
    private Integer allowedRetries;

    /** Motivo que escribe el profesor. Solo lo ve el profesor, no viaja en el gate. */
    @Column(name = "note", length = NOTE_MAX_LENGTH)
    private String note;

    /** Profesor que la creó. */
    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    /** Último profesor que la modificó. */
    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    /** Última escritura. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * @param courseCohortId cohorte del nodo
     * @param nodeId nodo reabierto
     * @param studentId alumno beneficiado
     * @param professorId profesor que la crea
     * @param at momento de la creación
     * @return excepción nueva, sin valores; {@link #update} los completa
     */
    public static StudentNodeExceptionEntity create(UUID courseCohortId, UUID nodeId, UUID studentId,
                                                    UUID professorId, Instant at) {
        return StudentNodeExceptionEntity.builder()
                .courseCohortId(courseCohortId)
                .nodeId(nodeId)
                .studentId(studentId)
                .createdBy(professorId)
                .updatedBy(professorId)
                .updatedAt(at)
                .build();
    }

    /**
     * Reemplaza los valores de la excepción y la marca como la última escritura.
     * @param until fin propio de la ventana; null = la del nodo
     * @param retries intentos permitidos; null = los del nodo
     * @param text motivo; null si no hay
     * @param professorId profesor que escribe
     * @param at momento de la escritura
     */
    public void update(Instant until, Integer retries, String text, UUID professorId, Instant at) {
        this.availableUntil = until;
        this.allowedRetries = retries;
        this.note = text;
        this.updatedBy = professorId;
        this.updatedAt = at;
    }

    /**
     * Da de baja la excepción (baja lógica) y registra quién lo hizo.
     * @param professorId profesor que la quita
     * @param at momento de la baja
     */
    public void revoke(UUID professorId, Instant at) {
        softDelete(at);
        this.updatedBy = professorId;
        this.updatedAt = at;
    }
}
