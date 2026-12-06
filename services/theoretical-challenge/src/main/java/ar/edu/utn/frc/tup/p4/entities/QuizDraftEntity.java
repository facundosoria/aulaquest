package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Borrador del cuestionario que un profesor esta armando en el creador de desafios teoricos.
 *
 * <p>Cada profesor tiene a lo sumo un borrador vivo por curso, dentro de su organizacion. El contenido es JSON opaco: el back
 * no lo interpreta, solo valida su tamano. Guarda solo datos propios (autor, curso y contenido): no copia ids de
 * intentos ni de otros servicios.</p>
 */
@Entity
@Table(name = "quiz_draft", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class QuizDraftEntity extends SoftDeletable {

    /** Longitud maxima para el identificador del profesor, igual que en {@link ItemCategoryEntity}. */
    private static final int PROFESSOR_ID_LENGTH = 64;

    /** Identificador interno del borrador, generado por el back; no sale en la API. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** La organizacion del profesor; se fija al crear y no cambia. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** El profesor dueno del borrador (del GatewayPrincipal). */
    @Column(name = "professor_id", nullable = false, updatable = false, length = PROFESSOR_ID_LENGTH)
    private String professorId;

    /** El curso (cohorte de Cursos) del desafio; se fija al crear y no cambia. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** El cuestionario como JSON, tal como lo mando el profesor. */
    @Column(name = "content", nullable = false)
    @JdbcTypeCode(SqlTypes.JSON)
    private String content;

    /** Alta del borrador en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Control optimista. En {@code null} marca la fila nueva, asi el alta va por {@code persist} y nunca por un
     * {@code merge} que pise una fila ajena confirmada en el medio; despues, un guardado contra una baja (o al
     * reves) que cambio la fila choca en vez de resucitarla.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Ultimo reemplazo del contenido en UTC. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Crea un borrador nuevo, con alta y ultima modificacion en el mismo instante.
     *
     * @param owningOrganizationId la organizacion del profesor, del contexto validado
     * @param owner          el profesor dueno
     * @param cohortId       el curso del desafio
     * @param json           el contenido ya serializado
     * @param now            el instante del alta
     */
    public QuizDraftEntity(final UUID owningOrganizationId, final String owner, final UUID cohortId,
                           final String json, final Instant now) {
        this.id = UUID.randomUUID();
        this.organizationId = owningOrganizationId;
        this.professorId = owner;
        this.courseCohortId = cohortId;
        this.content = json;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /**
     * Reemplaza el contenido; la fecha de alta y el curso no cambian.
     *
     * @param json el contenido nuevo, ya serializado
     * @param now  el instante del reemplazo
     */
    public void replaceContent(final String json, final Instant now) {
        this.content = json;
        this.updatedAt = now;
    }
}
