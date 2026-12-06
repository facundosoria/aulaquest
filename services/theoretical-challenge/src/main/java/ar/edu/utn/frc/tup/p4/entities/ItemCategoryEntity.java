package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * HU110 - Una categoria del banco de preguntas.
 *
 * <p>BAN-07: con {@code courseCohortId} es del curso, como el banco (HU111): la ven y la usan todos sus
 * docentes, sin importar quien la creo. Sin curso es la categoria personal anterior, solo de su autor.
 * Ninguna viaja al catalogo (HU89). "Sin categoria" no es una fila de esta tabla: es la pregunta que no
 * tiene ninguna categoria visible.</p>
 */
@Entity
@Table(name = "item_categories", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class ItemCategoryEntity extends SoftDeletable {

    /** Largo maximo del nombre, ya recortado. */
    public static final int NAME_MAX_LENGTH = 60;

    /** Longitud maxima para el identificador de autor, igual que en {@link ItemEntity}. */
    private static final int AUTHOR_ID_LENGTH = 64;

    /** Identificador de la categoria. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * HU112 - The organization that owns the row. Set once, from the validated gateway context or the
     * persisted parent; never from a request body.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** El profesor dueno de la categoria (del GatewayPrincipal). */
    @Column(name = "author_id", nullable = false, updatable = false, length = AUTHOR_ID_LENGTH)
    private String authorId;

    /** BAN-07: el curso dueno de la categoria, o {@code null} para una categoria personal. */
    @Column(name = "course_cohort_id", updatable = false)
    private UUID courseCohortId;

    /** BAN-07: la categoria padre, del mismo curso, si es una subcategoria; un solo nivel. No cambia. */
    @Column(name = "parent_id", updatable = false)
    private Long parentId;

    /** El nombre que ve el profesor, recortado. */
    @Column(name = "name", nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    /** Fecha y hora del alta en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Crea una categoria nueva del profesor.
     *
     * @param owningOrganizationId HU112: the author's organization, from the validated context
     * @param owner         el profesor dueno
     * @param categoryName  el nombre ya recortado y validado
     * @param createdAtTime el instante del alta
     */
    public ItemCategoryEntity(final UUID owningOrganizationId, final String owner, final String categoryName,
                              final Instant createdAtTime) {
        this(owningOrganizationId, null, owner, categoryName, createdAtTime);
    }

    /**
     * BAN-07: crea una categoria del curso; {@code owner} queda como quien la creo.
     *
     * @param owningOrganizationId HU112: the author's organization, from the validated context
     * @param cohortId      el curso, o {@code null} para una categoria personal
     * @param owner         el profesor que la crea
     * @param categoryName  el nombre ya recortado y validado
     * @param createdAtTime el instante del alta
     */
    public ItemCategoryEntity(final UUID owningOrganizationId, final UUID cohortId, final String owner,
                              final String categoryName, final Instant createdAtTime) {
        this.organizationId = owningOrganizationId;
        this.courseCohortId = cohortId;
        this.authorId = owner;
        this.name = categoryName;
        this.createdAt = createdAtTime;
    }

    /**
     * BAN-07: si la categoria es del curso.
     *
     * @return {@code true} si tiene curso
     */
    public boolean isOfCourse() {
        return courseCohortId != null;
    }
}
