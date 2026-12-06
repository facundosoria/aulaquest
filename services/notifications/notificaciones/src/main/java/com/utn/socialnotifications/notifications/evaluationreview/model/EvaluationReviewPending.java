package com.utn.socialnotifications.notifications.evaluationreview.model;

import com.utn.socialnotifications.notifications.model.UserNotification;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Intento cuya nota de la IA quedó en revisión y ya se contó en el aviso agrupado del docente.
 *
 * <p>El grupo del aviso es el par (docente titular, {@code referenceKey}); la clave es el desafío o, si el
 * evento no lo trae, el curso. La fila se borra cuando llega el {@code SCORE_CALCULATED} del intento.</p>
 */
@Entity
@Table(name = "evaluation_review_pending")
@SuppressWarnings("PMD.CommentSize")
public class EvaluationReviewPending {

    /** Intento en revisión. */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false)
    private UUID attemptId;

    /** Organización del evento. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Curso (cohorte) del intento. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Desafío del intento, si el evento lo trae. */
    @Column(name = "challenge_id", updatable = false)
    private UUID challengeId;

    /** Docente titular al que se le avisa. */
    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    /** Grupo del aviso: el desafío, o el curso cuando no hay desafío. */
    @Column(name = "reference_key", nullable = false, updatable = false, length = UserNotification.REFERENCE_KEY_LENGTH)
    private String referenceKey;

    /** Momento en que se registró. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Requerido por JPA. */
    protected EvaluationReviewPending() {
        // Requerido por JPA.
    }

    /**
     * Crea el registro de un intento pendiente.
     *
     * @param attempt intento en revisión.
     * @param organization organización del evento.
     * @param course curso del intento.
     * @param challenge desafío, o nulo si el evento no lo trae.
     * @param teacher docente titular.
     * @param key grupo del aviso.
     * @param created momento del registro.
     */
    public EvaluationReviewPending(final UUID attempt, final UUID organization, final UUID course,
                                   final UUID challenge, final UUID teacher, final String key,
                                   final Instant created) {
        this.attemptId = Objects.requireNonNull(attempt, "attempt");
        this.organizationId = Objects.requireNonNull(organization, "organization");
        this.courseId = Objects.requireNonNull(course, "course");
        this.challengeId = challenge;
        this.teacherId = Objects.requireNonNull(teacher, "teacher");
        this.referenceKey = Objects.requireNonNull(key, "key");
        this.createdAt = Objects.requireNonNull(created, "created");
    }

    /**
     * Intento en revisión.
     *
     * @return el intento.
     */
    public UUID getAttemptId() {
        return attemptId;
    }

    /**
     * Organización del evento.
     *
     * @return la organización.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Curso del intento.
     *
     * @return el curso.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Desafío del intento.
     *
     * @return el desafío, o nulo.
     */
    public UUID getChallengeId() {
        return challengeId;
    }

    /**
     * Docente titular al que se avisa.
     *
     * @return el docente.
     */
    public UUID getTeacherId() {
        return teacherId;
    }

    /**
     * Grupo del aviso.
     *
     * @return la clave de referencia.
     */
    public String getReferenceKey() {
        return referenceKey;
    }

    /**
     * Momento del registro.
     *
     * @return el instante.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
