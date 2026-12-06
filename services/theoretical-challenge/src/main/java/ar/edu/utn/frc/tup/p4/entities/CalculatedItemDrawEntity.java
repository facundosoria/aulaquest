package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * El sorteo de una pregunta calculada en un intento (HU38, #3072, V20260927164000).
 *
 * <p>Una fila por intento y version de pregunta: la vista del alumno muestra estos
 * valores y la correccion recalcula la formula con estos mismos (HU38-CA3). No se
 * modifica nunca despues de crearse.</p>
 */
@Entity
@Table(
        name = "calculated_item_draw",
        schema = "teoricos",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_calculated_draw_delivery_item",
                columnNames = {"delivery_id", "item_version_id"}
        )
)
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CalculatedItemDrawEntity extends SoftDeletable {

    /** Identificador unico del sorteo. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** El intento del motor ({@code draft_attempt.delivery_id}). */
    @Column(name = "delivery_id", nullable = false, updatable = false)
    private UUID deliveryId;

    /** La version de la pregunta que se sorteo. */
    @Column(name = "item_version_id", nullable = false, updatable = false)
    private Long itemVersionId;

    /** El valor de cada variable por nombre, como texto JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "variable_values", nullable = false, updatable = false)
    private String variableValues;

    /** Las opciones mezcladas de una opcion multiple, como texto JSON; {@code null} en las otras. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "options", updatable = false)
    private String options;

    /** Cuando se sorteo. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
