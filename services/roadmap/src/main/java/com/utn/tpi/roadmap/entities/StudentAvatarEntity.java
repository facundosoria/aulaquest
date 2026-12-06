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
 * Tabla {@code student_avatar}: avatar 3D historico de un alumno en un curso
 * (#203). Ya no es la fuente de verdad: el avatar vigente es global
 * ({@link StudentGlobalAvatarEntity}) y esta tabla solo se lee para migrar el
 * avatar por curso mas reciente del alumno.
 */
@Entity
@Table(name = "student_avatar")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class StudentAvatarEntity extends BaseEntity {

    /** Tope de la estructura serializada del front (largo de la columna). */
    public static final int AVATAR_MAX_LENGTH = 2000;

    /** Organization that owns this avatar. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Curso-cohorte del avatar. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Alumno dueño del avatar. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Estructura opaca del front, serializada como JSON. */
    @Column(name = "avatar", nullable = false, length = AVATAR_MAX_LENGTH)
    private String avatar;

    /** Última escritura del avatar. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Reemplaza la estructura y la marca como la última escritura.
     * @param json avatar serializado del front
     * @param writtenAt momento de la escritura
     */
    public void replace(String json, Instant writtenAt) {
        this.avatar = json;
        this.updatedAt = writtenAt;
    }
}
