package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.AudienceRuleKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: una regla que restringe un desafio a un grupo o a un alumno.
 *
 * <p>El conjunto de reglas activas de un desafio es su audiencia. Sin reglas activas, el desafio es para todos.
 * Cambiar la audiencia da de baja las reglas que salen y crea las que entran: nunca se borra fisicamente (HU20).</p>
 */
@Entity
@Table(name = "challenge_audience_rule", schema = "teoricos")
@Getter
@NoArgsConstructor
public class ChallengeAudienceRuleEntity extends SoftDeletable implements Persistable<UUID> {

    /** Largo del tipo de regla en la base: el mayor valor es GROUP o STUDENT. */
    private static final int RULE_KIND_LENGTH = 16;

    /** Largo del id de quien creo la regla, igual que en el desafio. */
    private static final int CREATED_BY_LENGTH = 64;

    /** Identificador de la regla, asignado al crearla. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** El desafio del motor al que restringe. */
    @Column(name = "challenge_id", nullable = false, updatable = false)
    private UUID challengeId;

    /** Si la regla apunta a un grupo o a un alumno. */
    @Enumerated(EnumType.STRING)
    @Column(name = "rule_kind", nullable = false, length = RULE_KIND_LENGTH, updatable = false)
    private AudienceRuleKind ruleKind;

    /** El id del grupo de Cursos o del alumno, segun {@link #ruleKind}. */
    @Column(name = "ref_id", nullable = false, updatable = false)
    private UUID refId;

    /** El profesor que la agrego. */
    @Column(name = "created_by", nullable = false, length = CREATED_BY_LENGTH, updatable = false)
    private String createdBy;

    /** Cuando la agrego, en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Nueva hasta que se inserta o se lee: evita el SELECT previo de {@code merge}. */
    @Transient
    @Getter(AccessLevel.NONE)
    private boolean fresh;

    /**
     * Crea una regla activa con un id nuevo.
     *
     * @param challenge el desafio del motor
     * @param kind      grupo o alumno
     * @param ref       el id del grupo o del alumno
     * @param author    el profesor que la agrega
     * @param at        instante de la alta
     */
    public ChallengeAudienceRuleEntity(final UUID challenge, final AudienceRuleKind kind, final UUID ref,
                                       final String author, final Instant at) {
        this.id = UUID.randomUUID();
        this.challengeId = challenge;
        this.ruleKind = kind;
        this.refId = ref;
        this.createdBy = author;
        this.createdAt = at;
        this.fresh = true;
    }

    /** @return el id de la regla */
    @Override
    public UUID getId() {
        return id;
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
