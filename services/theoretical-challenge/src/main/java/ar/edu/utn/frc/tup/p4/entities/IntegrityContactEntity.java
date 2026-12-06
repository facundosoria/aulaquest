package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** HU117: un contacto del profesor con el alumno desde una alerta de integridad. Historial inmutable en la practica. */
@Entity
@Table(name = "integrity_contact", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class IntegrityContactEntity extends SoftDeletable {

    /** Largo de la columna del profesor, el mismo que fija la migracion. */
    private static final int ACTOR_ID_LENGTH = 64;

    /** Largo maximo del mensaje, el mismo que fija la migracion y la validacion del pedido. */
    private static final int MESSAGE_LENGTH = 500;

    /** Identificador del contacto. */
    @Id
    private UUID id;

    /** Alerta que origino el contacto. */
    @Column(name = "flag_id", nullable = false)
    private UUID flagId;

    /** Evaluacion de la alerta. */
    @Column(name = "evaluation_id", nullable = false)
    private UUID evaluationId;

    /** Profesor, o administrador, que envio el contacto. */
    @Column(name = "actor_id", nullable = false, length = ACTOR_ID_LENGTH)
    private String actorId;

    /** Texto que el alumno recibe en la notificacion. */
    @Column(name = "message", nullable = false, length = MESSAGE_LENGTH)
    private String message;

    /** Instante en que el profesor envio el contacto. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Crea un contacto ya enviado.
     *
     * @param contact    identificador del contacto
     * @param alert      alerta contactada
     * @param evaluation evaluacion de la alerta
     * @param teacher    profesor que envia el contacto
     * @param text       texto para el alumno
     * @param sentAt     instante del envio
     */
    public IntegrityContactEntity(final UUID contact, final UUID alert, final UUID evaluation,
                                  final String teacher, final String text, final Instant sentAt) {
        this.id = contact;
        this.flagId = alert;
        this.evaluationId = evaluation;
        this.actorId = teacher;
        this.message = text;
        this.createdAt = sentAt;
    }
}
