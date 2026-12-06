package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

/**
 * HU110 - Que una pregunta del banco esta en una categoria de su mismo profesor.
 *
 * <p>Cambiar las categorias de una pregunta no toca sus versiones: la categoria es de la pregunta y
 * no de su contenido. Quitar la asociacion es una baja logica (HU20) y volver a ponerla reactiva la
 * misma fila, porque la clave es el par pregunta-categoria.</p>
 */
@Entity
@Table(name = "item_category_links", schema = "teoricos")
@IdClass(ItemCategoryLinkEntity.Key.class)
@Getter
@NoArgsConstructor
public class ItemCategoryLinkEntity extends SoftDeletable {

    /** La pregunta del banco. */
    @Id
    @Column(name = "item_id", nullable = false, updatable = false)
    private Long itemId;

    /** La categoria, del mismo profesor que la pregunta. */
    @Id
    @Column(name = "category_id", nullable = false, updatable = false)
    private Long categoryId;

    /** Cuando se asocio por primera vez, en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Asocia una pregunta a una categoria.
     *
     * @param item       la pregunta
     * @param category   la categoria
     * @param linkedAt   el instante de la asociacion
     */
    public ItemCategoryLinkEntity(final Long item, final Long category, final Instant linkedAt) {
        this.itemId = item;
        this.categoryId = category;
        this.createdAt = linkedAt;
    }

    /**
     * Vuelve a poner una asociacion que se habia quitado.
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void restore() {
        setDeletedAt(null);
    }

    /**
     * La clave compuesta de la asociacion.
     */
    @Getter
    @NoArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {

        /** Version del contrato de serializacion de la clave. */
        @Serial
        private static final long serialVersionUID = 1L;

        /** La pregunta. */
        private Long itemId;

        /** La categoria. */
        private Long categoryId;
    }
}
