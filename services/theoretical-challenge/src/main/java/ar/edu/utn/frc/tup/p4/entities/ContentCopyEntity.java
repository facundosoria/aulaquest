package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * HU89: una copia de contenido que pidio el motor para su marketplace (G09-HU46).
 *
 * <p>El desafio destino es la clave: el motor lo elige antes de llamar y lo repite en cada
 * reintento. Guardar lo que se pidio permite contestar un reintento con la misma copia, y
 * rechazar con 409 otro pedido sobre el mismo destino, aunque el origen ya no sea el mismo.</p>
 */
@Entity
@Table(name = "content_copies", schema = "teoricos")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ContentCopyEntity extends SoftDeletable {

    /** Largo del id del profesor, igual que en el contenido. */
    private static final int PROFESSOR_ID_LENGTH = 64;

    /** Largo de la revision, el mismo que le reservo el motor. */
    private static final int REVISION_LENGTH = 100;

    /** El desafio nuevo del motor, que recibe la copia. */
    @Id
    @Column(name = "new_challenge_id", nullable = false, updatable = false)
    private UUID newChallengeId;

    /** El desafio publicado del que se copio. */
    @Column(name = "source_challenge_id", nullable = false, updatable = false)
    private UUID sourceChallengeId;

    /** El contenido vigente del desafio publicado al momento de copiar. */
    @Column(name = "source_content_id", nullable = false, updatable = false)
    private UUID sourceContentId;

    /** La revision que el motor congelo al publicar y que se verifico antes de copiar. */
    @Column(name = "source_revision", nullable = false, updatable = false, length = REVISION_LENGTH)
    private String sourceRevision;

    /** El profesor que copia, dueno del contenido nuevo. */
    @Column(name = "target_professor_id", nullable = false, updatable = false, length = PROFESSOR_ID_LENGTH)
    private String targetProfessorId;

    /**
     * F-01: la cohorte destino cuando la copia se publica en una cohorte. {@code null} cuando la copia queda
     * en el banco personal del profesor, que es el comportamiento anterior a F-01.
     */
    @Column(name = "destination_course_cohort_id", updatable = false)
    private UUID destinationCourseCohortId;

    /** El contenido creado por la copia. */
    @Column(name = "content_id", nullable = false, updatable = false)
    private UUID contentId;

    /** Cuando se confirmo la copia, en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Una copia al banco personal del profesor, sin cohorte destino.
     *
     * @param newChallenge    el desafio destino
     * @param sourceChallenge el desafio de origen
     * @param sourceContent   el contenido vigente que se copio
     * @param revision        la revision verificada
     * @param professor       el profesor que copia
     * @param createdContent  el contenido creado
     * @param at              el instante de la copia
     */
    public ContentCopyEntity(final UUID newChallenge, final UUID sourceChallenge, final UUID sourceContent,
                             final String revision, final String professor, final UUID createdContent,
                             final Instant at) {
        this(newChallenge, sourceChallenge, sourceContent, revision, professor, null, createdContent, at);
    }
}
