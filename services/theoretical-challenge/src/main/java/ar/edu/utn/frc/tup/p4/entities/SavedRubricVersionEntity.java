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
 * D24 T-R4 - Una version de una rubrica guardada. No se edita: editar la rubrica crea la version siguiente. Sus
 * criterios estan en {@link SavedRubricCriterionEntity}.
 */
@Entity
@Table(name = "saved_rubric_version", schema = "teoricos")
@Getter
@NoArgsConstructor
public class SavedRubricVersionEntity extends SoftDeletable {

    /** Largo maximo del nombre. */
    public static final int NAME_LENGTH = 100;

    /** Largo maximo de la descripcion. */
    public static final int DESCRIPTION_LENGTH = 1000;

    /** Identificador interno de la version. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** La rubrica guardada. */
    @Column(name = "saved_rubric_id", nullable = false, updatable = false)
    private UUID savedRubricId;

    /** El numero de version, desde 1. */
    @Column(name = "version", nullable = false, updatable = false)
    private int version;

    /** El nombre visible. */
    @Column(name = "name", nullable = false, updatable = false, length = NAME_LENGTH)
    private String name;

    /** Para que sirve, opcional. */
    @Column(name = "description", updatable = false, length = DESCRIPTION_LENGTH)
    private String description;

    /** La instruccion general que viaja con los criterios ({@code grading_instructions}), opcional. */
    @Column(name = "general_instructions", updatable = false, columnDefinition = "TEXT")
    private String generalInstructions;

    /** Quien escribio esta version. */
    @Column(name = "author_id", nullable = false, updatable = false, length = SavedLibraryEntry.AUTHOR_ID_LENGTH)
    private String authorId;

    /** Fecha y hora de esta version en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Una version nueva.
     *
     * @param rubricId      la rubrica guardada
     * @param number        el numero de version
     * @param text          el nombre, la descripcion y la instruccion general
     * @param author        quien la escribe
     * @param createdAtTime el instante
     */
    public SavedRubricVersionEntity(final UUID rubricId, final int number, final RubricText text,
                                    final String author, final Instant createdAtTime) {
        super();
        this.savedRubricId = rubricId;
        this.version = number;
        this.name = text.name();
        this.description = text.description();
        this.generalInstructions = text.generalInstructions();
        this.authorId = author;
        this.createdAt = createdAtTime;
    }

    /**
     * Los textos propios de una rubrica, sin sus criterios.
     *
     * @param name                el nombre visible
     * @param description         para que sirve, o {@code null}
     * @param generalInstructions la instruccion general, o {@code null}
     */
    public record RubricText(String name, String description, String generalInstructions) {

        /**
         * Sin textos, que son criterio del docente.
         *
         * @return una representacion sin textos
         */
        @Override
        public String toString() {
            return "RubricText[textos=omitidos]";
        }
    }
}
