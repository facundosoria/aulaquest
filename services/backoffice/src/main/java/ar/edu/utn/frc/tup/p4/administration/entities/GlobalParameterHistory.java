package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Immutable history of every version of a global parameter and the reason
 * for its change (US-01 / CA1). Stored in the administration schema.
 */
@Entity
@Table(name = "global_parameter_history", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GlobalParameterHistory {

    /** Column length of the parameter key. */
    private static final int KEY_LENGTH = 50;

    /** Column length of the author. */
    private static final int AUTHOR_LENGTH = 100;

    /** Technical identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Registry key, e.g. PAR-13. */
    @Column(name = "param_key", nullable = false, length = KEY_LENGTH)
    private String paramKey;

    /** Value of this version, free JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "`value`", nullable = false)
    private Object value;

    /** Version number this row records. */
    @Column(name = "version", nullable = false)
    private Integer version;

    /** Reason given for the change. */
    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    /** Author of the change. */
    @Column(name = "updated_by", length = AUTHOR_LENGTH)
    private String updatedBy;

    /** Instant of the change. */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
