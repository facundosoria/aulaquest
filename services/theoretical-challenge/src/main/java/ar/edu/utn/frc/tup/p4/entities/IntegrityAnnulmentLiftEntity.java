package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Levantamiento de una anulacion de integridad: la rectificacion manual de la nota de un intento anulado
 * saca de la vigencia las resoluciones ANNUL_ITEM / ANNUL_ATTEMPT del intento. El asiento de la resolucion
 * (HU116) no cambia; este registro guarda quien y cuando la levanto, y con que rectificacion.
 *
 * <p>La app inserta y lee; la base no admite cambiar las columnas (ver la migracion). Lleva baja logica (HU20).</p>
 */
@Entity
@Table(name = "integrity_annulment_lift", schema = "teoricos")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IntegrityAnnulmentLiftEntity extends SoftDeletable {

    /** Longitud del actor, igual que {@code grade_rectification.actor_id}. */
    private static final int ACTOR_LENGTH = 64;

    /** Identificador del levantamiento. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** La resolucion ANNUL_* que deja de estar vigente. */
    @Column(name = "resolution_id", nullable = false, updatable = false)
    private UUID resolutionId;

    /** La rectificacion de nota que la levanto. */
    @Column(name = "rectification_id", nullable = false, updatable = false)
    private UUID rectificationId;

    /** Quien rectifico la nota, tal como lo trajo el gateway. */
    @Column(name = "lifted_by", nullable = false, updatable = false, length = ACTOR_LENGTH)
    private String liftedBy;

    /** Cuando se levanto. */
    @Column(name = "lifted_at", nullable = false, updatable = false)
    private Instant liftedAt;
}
