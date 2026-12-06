package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * D24 T-R4 - Una rubrica de la biblioteca del curso. Su contenido esta en sus versiones
 * ({@link SavedRubricVersionEntity}).
 */
@Entity
@Table(name = "saved_rubric", schema = "teoricos")
@NoArgsConstructor
public class SavedRubricEntity extends SavedLibraryEntry {

    /**
     * Una cabecera nueva.
     *
     * @param entryId              el id, generado por la app
     * @param owningOrganizationId la organizacion del contexto validado
     * @param cohortId             el curso
     * @param author               quien la crea
     * @param createdAtTime        el instante del alta
     * @param entryKind            criterio o penalizacion
     */
    public SavedRubricEntity(final UUID entryId, final UUID owningOrganizationId, final UUID cohortId,
                             final String author, final Instant createdAtTime, final LibraryKind entryKind) {
        super(entryId, owningOrganizationId, cohortId, author, createdAtTime, entryKind);
    }
}
