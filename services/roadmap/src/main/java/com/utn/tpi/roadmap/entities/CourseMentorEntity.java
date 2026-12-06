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
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Personaje guía del curso (HU-69, T-69.2): el nombre y el aspecto que eligió el
 * profesor para Hernán. Uno por curso-cohorte; null = valor por defecto del front.
 */
@Entity
@Table(name = "course_mentor")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class CourseMentorEntity extends BaseEntity {

    /** Largo máximo del nombre (largo de la columna). */
    public static final int NAME_MAX_LENGTH = 40;

    /** Tope del aspecto serializado del front (largo de la columna). */
    public static final int LOOK_MAX_LENGTH = 2000;

    /** Organization that owns the course mentor. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Curso-cohorte del personaje. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Nombre elegido por el profesor; null = «Hernán». */
    @Column(name = "name", length = NAME_MAX_LENGTH)
    private String name;

    /** Aspecto elegido, JSON opaco del front; null = el de por defecto. */
    @Column(name = "look", length = LOOK_MAX_LENGTH)
    private String look;

    /** Quién lo cambió por última vez; null sin autor. */
    @Column(name = "updated_by")
    private UUID updatedBy;

    /** Última escritura. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Reemplaza nombre y aspecto (reemplazo completo, no merge).
     * @param newName nombre, o null para el de por defecto
     * @param lookJson aspecto serializado, o null para el de por defecto
     * @param editedBy quién lo cambió
     * @param writtenAt momento de la escritura
     */
    public void replace(String newName, String lookJson, UUID editedBy, Instant writtenAt) {
        this.name = newName;
        this.look = lookJson;
        this.updatedBy = editedBy;
        this.updatedAt = writtenAt;
    }
}
