package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * D24 T-R4 - La cabecera de algo guardado en la biblioteca del curso: un criterio suelto o una rubrica (y,
 * con las penalizaciones, una penalizacion suelta o un conjunto: ver {@link LibraryKind}).
 *
 * <p>Es del curso y no del autor (HU111): cualquier docente del curso la ve y la usa. El contenido vive en sus
 * versiones; la cabecera solo dice de que curso es, quien la creo y si se dio de baja.</p>
 */
@MappedSuperclass
@Getter
@NoArgsConstructor
public abstract class SavedLibraryEntry extends SoftDeletable {

    /** Longitud maxima del identificador de autor, igual que en {@link ItemEntity}. */
    public static final int AUTHOR_ID_LENGTH = 64;

    /** Largo de la columna {@code kind}. */
    private static final int KIND_LENGTH = 16;

    /** El id publico; UUID porque la pregunta guarda {@code saved_rubric_ref.id} como UUID. */
    @Id
    private UUID id;

    /** HU112: la organizacion duena, del contexto validado del gateway. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** El curso de la biblioteca. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Quien la creo, del GatewayPrincipal. */
    @Column(name = "author_id", nullable = false, updatable = false, length = AUTHOR_ID_LENGTH)
    private String authorId;

    /** Fecha y hora del alta en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Penalizaciones (2026-11-12): si es un criterio (o rubrica) o una penalizacion (o conjunto). */
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false, length = KIND_LENGTH)
    private LibraryKind kind;

    /**
     * Una cabecera nueva.
     *
     * @param entryId              el id, generado por la app
     * @param owningOrganizationId la organizacion del contexto validado
     * @param cohortId             el curso
     * @param author               quien la crea
     * @param createdAtTime        el instante del alta
     * @param entryKind            criterio o penalizacion; no cambia nunca
     */
    protected SavedLibraryEntry(final UUID entryId, final UUID owningOrganizationId, final UUID cohortId,
                                final String author, final Instant createdAtTime, final LibraryKind entryKind) {
        super();
        this.id = entryId;
        this.organizationId = owningOrganizationId;
        this.courseCohortId = cohortId;
        this.authorId = author;
        this.createdAt = createdAtTime;
        this.kind = entryKind;
    }
}
