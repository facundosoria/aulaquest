package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** CI-76: historial transaccional de las versiones del cuestionario, sin datos de alumnos. */
@Entity
@Table(name = "challenge_history", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class ChallengeHistoryEntity extends SoftDeletable {
    /** Identificador del evento de auditoria. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** HU112: organizacion del desafio, copiada del contenido persistido. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;
    /** Desafio del Motor. */
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;
    /** Version resultante o afectada. */
    @Column(name = "content_id", nullable = false)
    private UUID contentId;
    /** Numero correlativo de la version dentro del desafio. */
    @Column(name = "version_number", nullable = false)
    private long versionNumber;
    /** Operacion realizada. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChallengeOperation operation;
    /** Identidad que realizo el cambio. */
    @Column(name = "actor_id", nullable = false)
    private String actorId;
    /** Rol del curso; ausente cuando el evento del Motor no lo informa. */
    @Column(name = "actor_role")
    private String actorRole;
    /** Origen de una restauracion. */
    @Column(name = "restored_from_content_id")
    private UUID restoredFromContentId;
    /** Resumen estructurado con claves canonicas. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String detail;
    /** Instante UTC de la operacion. */
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
}
