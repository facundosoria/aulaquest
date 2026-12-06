package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entidad de persistencia que materializa la proyeccion del progreso
 * de un alumno en un desafio y curso determinados.
 */
@Entity
@Table(
        name = "challenge_progress",
        indexes = {
                @Index(name = "idx_challenge_progress_student_challenge", columnList = "student_id, challenge_id"),
                @Index(name = "idx_challenge_progress_course_id", columnList = "course_id")
        },
        uniqueConstraints = @UniqueConstraint(
                name = "uq_challenge_progress_student_challenge_course",
                columnNames = {"student_id", "challenge_id", "course_id"}
        )
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChallengeProgressEntity {

    /** Longitud maxima de la columna de estado. */
    private static final int STATUS_LENGTH = 30;

    /** Identificador unico del registro de progreso. */
    @Id
    private UUID id;

    /** Organization of the progress, taken from its attempts. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador del alumno. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Identificador del desafio. */
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;

    /** Identificador del curso al que pertenece el contexto. */
    @Column(name = "course_id", nullable = false)
    private UUID courseId;

    /** Estado del progreso del alumno en el desafio. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATUS_LENGTH)
    private ChallengeProgressStatus status;

    /** Cantidad de intentos consumidos por el alumno. */
    @Column(name = "attempts_used", nullable = false)
    private Integer attemptsUsed;

    /** Cantidad de intentos restantes disponibles para el alumno. */
    @Column(name = "attempts_left", nullable = false)
    private Integer attemptsLeft;

    /** Identificador del usuario que creo el registro. */
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    /** Fecha y hora de creacion del registro. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Fecha y hora de ultima actualizacion. */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /** Fecha y hora de baja logica. */
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
