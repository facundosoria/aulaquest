package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** HU113: hecho de telemetría recibido para un intento; nunca se devuelve en lecturas del alumno.
 * Los instantes del cliente y del servidor son {@code Instant} sobre {@code timestamptz} (CI-76).
 *
 * <p>El id lo asigna el servicio, así que la entidad dice si es nueva ({@link Persistable}): sin eso,
 * {@code saveAll} hace un {@code merge} con un SELECT por evento antes de insertar, y un lote de 200
 * eventos pasaba del p95 de 80 ms de HU113 CA2.</p> */
@Entity
@Table(name = "attempt_telemetry_event", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class AttemptTelemetryEventEntity extends SoftDeletable implements Persistable<UUID> {
    /** Identificador persistido del hecho. */
    @Id
    private UUID id;

    /** Intento al que pertenece el evento. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Secuencia idempotente dentro del intento. */
    @Column(name = "seq", nullable = false)
    private long sequence;

    /** Largo de la columna del tipo, el mismo que fija la migración. */
    private static final int TYPE_LENGTH = 32;

    /** Tipo del catálogo cerrado HU113. */
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = TYPE_LENGTH)
    private TelemetryEventType type;

    /** Instante declarado por el navegador. */
    @Column(name = "client_ts", nullable = false)
    private Instant clientTs;

    /** Instante de recepción medido por el servicio. */
    @Column(name = "server_ts", nullable = false)
    private Instant serverTimestamp;

    /** Pregunta activa, si el hecho se refiere a una pregunta. */
    @Column(name = "item_version_id")
    private Long itemVersionId;

    /** Datos del evento en JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "data", nullable = false)
    private String data;

    /** Si todavía no se guardó: un evento recibido se inserta, nunca se actualiza. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean fresh;

    /**
     * Crea un hecho validado listo para persistir.
     * @param deliveryId intento propietario
     * @param eventSequence secuencia del cliente
     * @param eventType tipo del catálogo
     * @param clientAt instante del cliente
     * @param serverAt instante de recepción
     * @param versionId pregunta activa, si corresponde
     * @param eventData datos JSON del evento
     */
    public AttemptTelemetryEventEntity(final UUID deliveryId, final long eventSequence,
                                       final TelemetryEventType eventType, final Instant clientAt,
                                       final Instant serverAt, final Long versionId, final String eventData) {
        this.id = UUID.randomUUID();
        this.attemptId = deliveryId;
        this.sequence = eventSequence;
        this.type = eventType;
        this.clientTs = clientAt;
        this.serverTimestamp = serverAt;
        this.itemVersionId = versionId;
        this.data = eventData;
        this.fresh = true;
    }

    /** @return {@code true} hasta que el evento se guarda o se lee de la base */
    @Override
    public boolean isNew() {
        return fresh;
    }

    /** Marca el evento como guardado al insertarlo o al leerlo. */
    @PostPersist
    @PostLoad
    void markStored() {
        this.fresh = false;
    }
}
