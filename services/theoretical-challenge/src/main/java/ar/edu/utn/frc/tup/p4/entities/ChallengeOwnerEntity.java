package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Setter;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * HU64: el profesor dueno de un desafio del motor, el primero que le compuso contenido.
 *
 * <p>El id es el del Motor, asi que la entidad dice si es nueva ({@link Persistable}): con {@code merge}, un
 * reclamo que encontro la tabla vacia y llega despues de que el archivado inserto la fila haria UPDATE y le
 * borraria la baja. Como insert, choca con la PK.</p>
 */
@Entity
@Table(name = "challenge_owner", schema = "teoricos")
@Getter
@NoArgsConstructor
@Setter
public class ChallengeOwnerEntity extends SoftDeletable implements Persistable<UUID> {

    /** Largo del id del profesor, igual que en el contenido. */
    private static final int AUTHOR_ID_LENGTH = 64;

    /** El desafio del motor. */
    @Id
    @Column(name = "challenge_id", nullable = false, updatable = false)
    private UUID challengeId;

    /**
     * HU112 - The organization that owns the claim. Set once, from the validated gateway context or the
     * persisted parent; never from a request body.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private UUID organizationId;

    /** El profesor que lo reclamo. */
    @Column(name = "author_id", nullable = false, length = AUTHOR_ID_LENGTH)
    private String authorId;

    /** Cuando lo reclamo, en UTC. */
    @Column(name = "claimed_at", nullable = false)
    private Instant claimedAt;
    /** Baja definitiva recibida del Motor. */
    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    /** Actor informado por el Motor. */
    @Column(name = "deactivated_by", length = AUTHOR_ID_LENGTH)
    private String deactivatedBy;

    /** Quien cambio la audiencia del desafio por ultima vez; null mientras nunca se haya cambiado. */
    @Column(name = "audience_updated_by", length = AUTHOR_ID_LENGTH)
    private String audienceUpdatedBy;

    /** Cuando cambio la audiencia por ultima vez, en UTC. */
    @Column(name = "audience_updated_at")
    private Instant audienceUpdatedAt;

    /** Nueva hasta que se inserta o se lee. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean fresh;

    /**
     * Registra el primer reclamo del desafio.
     * @param challenge identificador del Motor
     * @param owningOrganizationId HU112: organizacion del contexto validado; nunca la de un cuerpo de pedido
     * @param author creador
     * @param at instante del reclamo
     */
    public ChallengeOwnerEntity(final UUID challenge, final UUID owningOrganizationId, final String author,
                                final Instant at) {
        this.challengeId = challenge;
        this.organizationId = owningOrganizationId;
        this.authorId = author;
        this.claimedAt = at;
        this.fresh = true;
    }

    /** @return el desafio del motor */
    @Override
    public UUID getId() {
        return challengeId;
    }

    /** @return {@code true} hasta que la fila se inserta o se lee de la base */
    @Override
    public boolean isNew() {
        return fresh;
    }

    /** Marca la fila como guardada al insertarla o al leerla. */
    @PostPersist
    @PostLoad
    void markStored() {
        this.fresh = false;
    }
}
