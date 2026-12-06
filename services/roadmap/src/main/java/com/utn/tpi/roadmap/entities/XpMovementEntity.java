package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.XpSourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code xp_movement}: registro append-only del XP recibido.
 * {@code eventId} único: un evento no suma dos veces.
 * Nunca se recalcula el XP histórico (RF-CFG-06): una anulación futura
 * es un movimiento compensatorio, nunca un update ni un borrado.
 * Baja lógica (RF-NFR-01, sin excepciones).
 */
@Entity
@Table(name = "xp_movement")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class XpMovementEntity {

    /** Estado de la fila que compensa un intento revertido. */
    public static final String STATUS_REVERSED = "REVERSED";

    /** Owning organization. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Evento de origen (idempotencia). */
    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    /** Cohorte (Courses, courseCohortId). */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Estudiante. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Desafío del motor; null solo en filas {@link XpSourceType#MARKET_CHEST}. */
    @Column(name = "challenge_id")
    private UUID challengeId;

    /** Origen del XP (#476): decide si la fila es avance académico. */
    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false)
    @Builder.Default
    private XpSourceType sourceType = XpSourceType.CHALLENGE;

    /** Id externo del origen: el {@code order_id} de Mercado; null en filas del Motor. */
    @Column(name = "reference_id")
    private String referenceId;

    /** Sección donde se ganó; null si el desafío no está en el roadmap. */
    @Column(name = "section_id")
    private UUID sectionId;

    /** Roadmap donde se ganó (T-17.3); null solo en datos viejos sin roadmap. */
    @Column(name = "roadmap_id")
    private UUID roadmapId;

    /**
     * Foto del modo al registrarlo (T-17.3): true si sumó a {@code total_xp};
     * false si es XP propio de un roadmap en modo ROADMAP.
     */
    @Column(name = "counted_in_course", nullable = false)
    @Builder.Default
    private boolean countedInCourse = true;

    /** XP recibido. */
    @Column(nullable = false)
    private long xp;

    /**
     * Parte de {@link #xp} que es bono (#518); nunca lo supera.
     * Reversión y rectificación lo compensan.
     */
    @Column(name = "bonus_xp", nullable = false)
    private long bonusXp;

    /** Nota de Motor en su escala; null si no hubo corrección. */
    @Column(name = "score")
    private Integer score;

    /** Escala explícita de Motor; null en datos históricos sin esa información. */
    @Column(name = "max_score")
    private Integer maxScore;

    /** Mínimos comprobados; null no equivale a true ni a false. */
    @Column(name = "required_minimums_met")
    private Boolean requiredMinimumsMet;

    /** Dispensa de mínimos de la revisión; null si no se informó. */
    @Column(name = "minimums_waived")
    private Boolean minimumsWaived;

    /** XP total solicitado por Motor, antes de aplicar D4; permite comparar reenvíos. */
    @Column(name = "target_experience")
    private Long targetExperience;

    /** Revisión previa declarada por Motor, independiente de source_revision. */
    @Column(name = "previous_result_revision")
    private Integer previousResultRevision;

    /** Revisión informativa del origen; nunca decide el orden institucional. */
    @Column(name = "source_revision")
    private Integer sourceRevision;

    /** Repetición de un nodo ya aprobado (#270): XP 0, nota fuera del ranking. */
    @Column(name = "post_pass_repeat", nullable = false)
    private boolean postPassRepeat;

    /** El cierre es del desafio tutorial del IDE; las rectificaciones lo heredan. */
    @Column(name = "ide_tutorial", nullable = false)
    private boolean ideTutorial;

    /** Suba de target: el intento deja de pagar y el nodo se reabre para rehacerlo. */
    @Column(name = "pending_redo", nullable = false)
    private boolean pendingRedo;

    /** Intento del Motor; null en eventos legacy sin id_attempt. */
    @Column(name = "id_attempt")
    private UUID attemptId;

    /** Revisión del resultado del intento; 1 en el cierre inicial. */
    @Column(name = "result_revision")
    private Integer resultRevision;

    /** Estado del intento al cerrarse. */
    @Column(name = "status")
    private String status;

    /** Nodo resuelto al registrar el cierre. */
    @Column(name = "node_id")
    private UUID nodeId;

    /** Número de intento reportado por el Motor. */
    @Column(name = "attempt_number")
    private Integer attemptNumber;

    /** Momento de registro. */
    @CreationTimestamp
    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    /** Momento de la baja lógica; null si está vigente (RF-NFR-01). */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /**
     * Indica si esta fila compensa la reversión del intento.
     * @return true si es la fila de reversión
     */
    public boolean isReversal() {
        return STATUS_REVERSED.equals(status);
    }

    /** Marca la baja lógica. */
    public void softDelete() {
        this.deletedAt = Instant.now();
    }
}
