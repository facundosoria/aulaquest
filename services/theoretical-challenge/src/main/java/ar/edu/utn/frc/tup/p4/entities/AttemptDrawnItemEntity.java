package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Bolsa de preguntas: una pregunta que recibio un intento de un contenido con reglas de sorteo, en la
 * posicion en que se le muestra. Incluye las fijas y las sorteadas.
 *
 * <p>Se escribe al abrir el intento y no cambia mas: la nota, la revision y el recalculo leen de aca
 * que preguntas vio el alumno. Un contenido sin reglas no escribe nada: todos reciben todo.</p>
 */
@Entity
@Table(
        name = "attempt_drawn_items",
        schema = "teoricos",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_attempt_drawn_item", columnNames = {"delivery_id", "content_item_id"}),
                @UniqueConstraint(name = "uq_attempt_drawn_item_order", columnNames = {"delivery_id", "item_order"})
        }
)
@Getter
@Setter
@NoArgsConstructor
public class AttemptDrawnItemEntity extends SoftDeletable {

    /** Identificador de la fila. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** El intento, el mismo {@code deliveryId} del borrador y de la evaluacion. */
    @Column(name = "delivery_id", nullable = false)
    private UUID deliveryId;

    /** La pregunta del contenido que recibio. */
    @Column(name = "content_item_id", nullable = false)
    private Long contentItemId;

    /** Su posicion dentro del intento, desde 1. */
    @Column(name = "item_order", nullable = false)
    private Integer order;

    /**
     * Una pregunta recibida por un intento.
     *
     * @param attemptId   el intento
     * @param itemId      la pregunta del contenido
     * @param itemOrder   la posicion dentro del intento, desde 1
     */
    public AttemptDrawnItemEntity(final UUID attemptId, final Long itemId, final Integer itemOrder) {
        this.deliveryId = attemptId;
        this.contentItemId = itemId;
        this.order = itemOrder;
    }
}
