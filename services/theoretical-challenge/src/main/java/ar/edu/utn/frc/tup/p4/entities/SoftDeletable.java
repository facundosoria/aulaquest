package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Superclase para todas las entidades que soportan baja logica (HU20, D10).
 *
 * <p>Ninguna entidad de la plataforma se elimina fisicamente de la base de datos:
 * cuando un registro se da de baja, se establece la marca temporal en {@code deletedAt}.
 * Permanece {@code null} mientras el registro se encuentre activo.</p>
 */
@MappedSuperclass
@Getter
@Setter
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class SoftDeletable {

    /**
     * Marca temporal de la baja logica, o {@code null} si el registro esta activo.
     */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /**
     * Indica si la entidad se encuentra dada de baja logicamente.
     *
     * @return {@code true} si {@code deletedAt} no es nulo, {@code false} en caso contrario
     */
    public boolean isDeleted() {
        return deletedAt != null;
    }

    /**
     * Marca la entidad como dada de baja logicamente en el instante proporcionado.
     *
     * @param instant fecha y hora en que se produce la baja
     */
    public void markDeleted(final Instant instant) {
        this.deletedAt = instant;
    }
}
