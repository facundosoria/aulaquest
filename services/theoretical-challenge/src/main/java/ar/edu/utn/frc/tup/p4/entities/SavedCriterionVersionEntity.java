package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * D24 T-R4 - Una version de un criterio guardado. No se edita: editar el criterio crea la version siguiente, asi
 * una pregunta o una rubrica que copio esta version sigue sabiendo que texto tenia.
 */
@Entity
@Table(name = "saved_criterion_version", schema = "teoricos")
@Getter
@NoArgsConstructor
public class SavedCriterionVersionEntity extends SoftDeletable {

    /** Largo maximo de la clave, igual que en la pregunta. */
    private static final int KEY_LENGTH = 40;

    /** Largo maximo del nombre, igual que en la pregunta. */
    private static final int NAME_LENGTH = 100;

    /** Largo maximo de la descripcion, igual que en la pregunta. */
    private static final int DESCRIPTION_LENGTH = 1000;

    /** Identificador interno de la version. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** El criterio guardado. */
    @Column(name = "saved_criterion_id", nullable = false, updatable = false)
    private UUID savedCriterionId;

    /** El numero de version, desde 1. */
    @Column(name = "version", nullable = false, updatable = false)
    private int version;

    /** La clave del criterio, como la usa la pregunta ({@code key} en el wire). */
    @Column(name = "criterion_key", nullable = false, updatable = false, length = KEY_LENGTH)
    private String criterionKey;

    /** El nombre visible. */
    @Column(name = "name", nullable = false, updatable = false, length = NAME_LENGTH)
    private String name;

    /** Que mira el criterio. */
    @Column(name = "description", nullable = false, updatable = false, length = DESCRIPTION_LENGTH)
    private String description;

    /** Quien escribio esta version. */
    @Column(name = "author_id", nullable = false, updatable = false, length = SavedLibraryEntry.AUTHOR_ID_LENGTH)
    private String authorId;

    /** Fecha y hora de esta version en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Una version nueva.
     *
     * @param criterionId   el criterio guardado
     * @param number        el numero de version
     * @param text          la clave, el nombre y la descripcion
     * @param author        quien la escribe
     * @param createdAtTime el instante
     */
    public SavedCriterionVersionEntity(final UUID criterionId, final int number, final CriterionText text,
                                       final String author, final Instant createdAtTime) {
        super();
        this.savedCriterionId = criterionId;
        this.version = number;
        this.criterionKey = text.key();
        this.name = text.name();
        this.description = text.description();
        this.authorId = author;
        this.createdAt = createdAtTime;
    }

    /**
     * El texto de esta version.
     *
     * @return la clave, el nombre y la descripcion
     */
    public CriterionText text() {
        return new CriterionText(criterionKey, name, description);
    }

    /**
     * El texto de un criterio: lo que se compara para saber si hace falta una version nueva.
     *
     * @param key         la clave
     * @param name        el nombre visible
     * @param description que mira el criterio
     */
    public record CriterionText(String key, String name, String description) {

        /**
         * Sin el nombre ni la descripcion, que son criterio del docente.
         *
         * @return una representacion sin textos
         */
        @Override
        public String toString() {
            return "CriterionText[textos=omitidos]";
        }
    }
}
