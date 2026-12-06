package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Una ejecucion de la anonimizacion del registro academico (HU19, extra de la HU).
 *
 * <p>Guarda quien la ejecuto, cuando, con que plazo de retencion y cuanto cambio. No guarda
 * ningun identificador de alumno, ni el original ni el codigo nuevo (D12): con el original y
 * una ejecucion de un solo alumno se reconstruye el vinculo que el proceso corta, y el par
 * original/nuevo seria la tabla de correspondencia que la HU prohibe (CA3).</p>
 *
 * <p>Es de solo escritura: nada la modifica despues de insertarla. Igual extiende
 * {@link SoftDeletable}, como las demas tablas que se escriben una sola vez (D10), para que el
 * test de arquitectura de HU20 no necesite una excepcion.</p>
 */
@Entity
@Table(name = "anonymization_run", schema = "teoricos")
@Getter
@NoArgsConstructor
public class AnonymizationRunEntity extends SoftDeletable {

    /** Longitud maxima del identificador del ADMIN, igual que los demas ids de usuario del esquema. */
    private static final int OPERATOR_ID_LENGTH = 64;

    /** Identificador de la ejecucion; lo asigna la aplicacion. */
    @Id
    private UUID id;

    /**
     * HU112 - The organization that owns the row. Set once, from the validated gateway context or the
     * persisted parent; never from a request body.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** El ADMIN que ejecuto el proceso, tal como lo trajo el gateway (HU19, dato obligatorio). */
    @Column(name = "executed_by", nullable = false, updatable = false, length = OPERATOR_ID_LENGTH)
    private String executedBy;

    /** Cuando se ejecuto (CI-76). */
    @Column(name = "executed_at", nullable = false, updatable = false)
    private Instant executedAt;

    /**
     * El plazo de retencion vigente al ejecutar (D13). Se guarda porque la property puede
     * cambiar: el registro tiene que seguir diciendo con que regla se anonimizo.
     */
    @Column(name = "retention_years", nullable = false, updatable = false)
    private Integer retentionYears;

    /** Cuantos alumnos distintos pidio el ADMIN en el lote. */
    @Column(name = "requested_students", nullable = false, updatable = false)
    private Integer requestedStudents;

    /** Cuantos de esos alumnos tenian algo que anonimizar y quedaron anonimizados. */
    @Column(name = "anonymized_students", nullable = false, updatable = false)
    private Integer anonymizedStudents;

    /** Cuantos intentos (filas de {@code draft_attempt}) cambiaron de identificador. */
    @Column(name = "anonymized_attempts", nullable = false, updatable = false)
    private Integer anonymizedAttempts;

    /**
     * Registra una ejecucion terminada.
     *
     * @param runId        el identificador de la ejecucion
     * @param owningOrganizationId HU112: the ADMIN's organization, the only one the run touched
     * @param operator     el ADMIN que la ejecuto
     * @param at           cuando se ejecuto
     * @param years        el plazo de retencion vigente
     * @param counts       lo que pidio el ADMIN y lo que cambio
     */
    public AnonymizationRunEntity(final UUID runId, final UUID owningOrganizationId, final String operator,
                                  final Instant at, final int years, final Counts counts) {
        this.id = runId;
        this.organizationId = owningOrganizationId;
        this.executedBy = operator;
        this.executedAt = at;
        this.retentionYears = years;
        this.requestedStudents = counts.requestedStudents();
        this.anonymizedStudents = counts.anonymizedStudents();
        this.anonymizedAttempts = counts.anonymizedAttempts();
    }

    /**
     * Los tres conteos de una ejecucion, juntos para no confundir el orden de tres enteros.
     *
     * @param requestedStudents  alumnos distintos pedidos en el lote
     * @param anonymizedStudents alumnos que tenian intentos y quedaron anonimizados
     * @param anonymizedAttempts intentos que cambiaron de identificador
     */
    public record Counts(int requestedStudents, int anonymizedStudents, int anonymizedAttempts) {
    }
}
